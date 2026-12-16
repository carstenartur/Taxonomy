# Ganze Architekturbausteine wiederverwenden

Im [Architektureditor](ARCHITECTURE_EDITOR.md) unter **Wiederverwendbare
Architekturbausteine** lassen sich ausgewählte Elemente und gerichtete Beziehungen
als gemeinsame Version vorbereiten. Eine Schnittstelle ist ein ausdrücklich
markiertes Element, das bei der Übernahme an ein bereits vorhandenes Element der
Zielarchitektur gebunden wird.

## Vorbereiten und veröffentlichen

1. Im Quellarbeitsbereich **Bausteinversion aus dieser Architektur vorbereiten**
   öffnen. Kennung, Versionsbezeichnung, Titel und Beschreibung eintragen.
2. Elemente, die tatsächlich benötigten Beziehungen und die Schnittstellen
   einzeln auswählen. Beide Enden jeder ausgewählten Beziehung müssen im
   Baustein enthalten sein.
3. Begründung und Änderungsvorschau prüfen und annehmen. Dadurch liegt die
   eingefrorene Definition in der Arbeitsarchitektur.
4. Eine Version erstellen und über den bestehenden Repository-Ablauf
   veröffentlichen. Erst die zentrale Version steht anderen Arbeitsbereichen zur
   Übernahme zur Verfügung.

Die Definition bewahrt den ausgewählten Graphen. Eine spätere Änderung seiner
Quelle aktualisiert sie nicht automatisch. Eine geänderte Definition erhält eine
neue Versionsbezeichnung.

## Übernehmen und aktualisieren

1. Im Zielarbeitsbereich **Baustein wiederverwenden oder aktualisieren** öffnen.
   Ein lesbares Quellrepository, den Zweig und die veröffentlichte
   Bausteinversion auswählen. Die Auswahl hält den genauen Quellstand fest;
   spätere Änderungen des Zweigs ändern eine übernommene Instanz nicht.
2. Eine neue Instanz benennen und jede Schnittstelle einem vorhandenen
   Zielelement zuordnen. Der Elementtyp muss passen; bei Katalogelementen muss
   zusätzlich die Katalogidentität übereinstimmen.
3. In der Vorschau die Zuordnungen, neuen Elemente, Beziehungsrichtungen und
   Konflikte prüfen. **Annehmen** speichert eine gemeinsame, rücknehmbare Änderung.
4. Für eine Aktualisierung die bestehende Instanz und einen neuen
   veröffentlichten Quellstand wählen. Die eigenen Elementkennungen bleiben
   erhalten. Haben Bearbeitende seit der Übernahme ein betroffenes Element
   oder eine ausgewählte Beziehung geändert, zeigt die Vorschau einen Konflikt.
   Das gilt auch für bereits vorhandene Beziehungen zwischen gebundenen
   Schnittstellen.
5. Abhängigkeiten außerhalb des Bausteins können das Entfernen alter Mitglieder
   verhindern. Diese Entscheidungen zuerst fachlich klären und anschließend
   erneut vorschauen.

Neue Beziehungen sind Vorschläge. Der Baustein liefert seine Struktur und
Herkunft; ob die Struktur die konkrete Anforderung erfüllt, wird im Zielprojekt
geprüft. Ein vorhandener Ablehnungsentscheid wird durch die Übernahme nicht
aufgehoben. Die Regeln des aktiven Architekturprofils gelten auch für die
eingefügten Beziehungen.

Eine Schnittstellenbindung hält den erforderlichen Elementtyp und, falls die
Quelle sie festlegt, die Katalogidentität fest. Ändert sich einer dieser Werte
später am Zielelement, bleibt eine vorgeschriebene Installation prüfbedürftig;
auch Aktualisierung und erneute Übernahme desselben Quellstands werden blockiert.
Lokale Änderungen an Titel oder Beschreibung bleiben möglich.

Instanzen aus älteren Zwischenständen ohne aufgezeichneten Schnittstellenvertrag
bleiben lesbar. Bei vorhandenen Schnittstellen gelten sie jedoch nicht als
erfüllte Pflicht und können nicht automatisch aktualisiert werden. Dafür ist
eine fachlich geprüfte Ersetzung erforderlich; eine automatische Migration oder
Ableitung des ursprünglichen Vertrags aus inzwischen veränderten Zielelementen
findet nicht statt.

## Organisationsregeln

Eine Regel bezieht sich auf ein Quellrepository und eine Bausteinkennung.
Die nächstgelegene Festlegung der ausgewählten Zielorganisation oder ihrer
übergeordneten Einheiten gilt. Regeln einer benachbarten Einheit gelten nicht.

| Regel | Wirkung |
|---|---|
| **PREFER – bevorzugen** | Der Baustein erscheint im Katalog vor gewöhnlichen Angeboten. Die Übernahme bleibt eine ausdrückliche Entscheidung. |
| **REQUIRE – vorschreiben** | Der Katalog hebt den Baustein hervor. Eine fehlende Instanz, ein geänderter Mitgliederstand oder eine unpassende Schnittstellenbindung bleibt als offene Pflicht sichtbar. |
| **EXCLUDE – ausschließen** | Neue Übernahmen und Aktualisierungen sind gesperrt. Bereits vorhandene Instanzen bleiben erhalten und werden als zu klärender Regelkonflikt genannt. |
| **Direkte Regel entfernen** | Die Festlegung der nächstgelegenen übergeordneten Einheit wird wieder wirksam, sofern eine vorhanden ist. |

Zum Entfernen wählen Sie die regelgebende Zielorganisation, **Eigene Regel
entfernen** und die gespeicherte Regel anhand von Organisation, Quellrepository
und Bausteinkennung. Prüfen und bestätigen Sie die Vorschau. Das bleibt möglich,
wenn das Quellrepository nicht mehr lesbar ist. Geerbte Regeln übergeordneter
Einheiten erscheinen nicht in dieser Auswahl.

Die Regeln und ihre Erfüllung gehören zur angezeigten Architekturversion.
Historische Stände behalten ihre damaligen Instanzen und Pflichten. Eine Regel
nimmt keine Elemente automatisch an und bescheinigt keine fachliche Abnahme.

## Dokument prüfen und freigeben

Aktivieren Sie in der Analyse **Wiederverwendbare C3-Teilarchitekturen prüfen**
und wählen Sie im Standardkatalog Nutzeranwendungen (UA) und Kerndienste (CR).
Probieren Sie die folgende Anforderung aus.

> Die Entscheidung ist zu dokumentieren. Die Sachbearbeitung muss den Antrag prüfen und die Leitung muss ihn anschließend freigeben.

Die Vorschau schlägt zwei Schritte vor. Die Sachbearbeitung prüft den Antrag.
Die Leitung erhält ihn im Zustand „geprüft“ zur Freigabe. Prüfen Sie beide
Akteure, das Dokument und die Reihenfolge am Originalsatz. Ersetzen Sie
„anschließend“ durch „gegebenenfalls“. Die Vorlage darf jetzt keine verbindliche
Übergabe ableiten.

Dasselbe Muster gilt für Bewertungsberichte im Vergabeverfahren und für
Notfall- und Wiederanlaufpläne beim Übergang zum Normalbetrieb. Wählen Sie
dafür auch Informationsprodukte (IP) und Geschäftsprozesse (BP). Das jeweilige
C3-Muster muss vollständig erkannt sein und die Dokumentrolle im gewählten
Umfang liegen. Die strikte ADMBw-Vorgabe unterdrückt diese Vorschläge.

Die [Zuordnungen der Ablaufvorlagen](../../taxonomy-analysis/src/main/resources/catalogue/fragments/workflows-v1.json)
legen die zulässigen Rollen, Akteure und Dokumentbezeichnungen fest. Die
[Regeln für zitierte Handlungen](../../taxonomy-knowledge/src/main/resources/catalogue/fragments/action-citations-v1.json)
präzisieren den Beleg für bereits erkannte Rollen. Die Vorschau verändert
keine gespeicherten Beziehungen und erteilt keine fachliche Freigabe.

[English guide](../en/ARCHITECTURE_BUILDING_BLOCKS.md)
