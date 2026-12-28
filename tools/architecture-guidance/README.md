# Architekturvorgaben vorbereiten und prüfen

Das [Profil für NAF 4.1](profiles/naf41.json) verknüpft Literatur, C3-Prozesse und Prüfregeln.
Unter **Gespeicherte Sichtenprüfung · NAF 4.1** zeigt die Anwendung den beim Abschluss einer Analyse
festgehaltenen Befund. Er gilt für die gesamte gespeicherte Analyse, unabhängig vom Diagrammfilter.
Der Fachentwurf aus `FunctionalDesign` hat einen eigenen L4-Eintrag. Der Browser wertet keine Regeln aus.
Bei Altständen ohne Befund und in der Kandidatenprüfung bleibt die Anzeige ausgeblendet.
Die Prüfung schreibt weder ins Architekturmodell noch ins ADMBw-Profil.

[Architekturbeurteilung und Prüfgrenzen](architecture-review.md)

## Redaktion und Wiederholung

Im Wurzelverzeichnis mit Node 24, ohne Installation weiterer Pakete oder Netzzugriff ausführen.

```bash
g=tools/architecture-guidance
p=$g/profiles/naf41.json
node "$g/catalogue.mjs" check "$p"
node "$g/test.mjs"
node "$g/catalogue.mjs" report "$p"
```

`build` statt `check` erzeugt aus geprüften Profilangaben das gemeinsame [Laufzeitprofil](../../taxonomy-knowledge/src/main/resources/data/architecture-guidance/naf41.json) und
die [Abdeckungszahlen](coverage/naf41.json) neu. Die Verarbeitung kontrolliert die Arbeitsmappenkennung,
Zeilen, Beschreibungsprüfsummen und beide Quellenfelder gegen den vorhandenen Freigabebericht.
Alle gerichteten Hypothesen mit betroffenen Endpunkten brauchen einen Einzelvermerk.
Der Bericht ergänzt den [C3-Releasebericht](../../docs/dev/CATALOGUE_RELEASE_PREPARATION.md).
Er erhöht dessen Zähler für extern belegte Beziehungen nicht.

### Literatur und Beleggrenzen

Die vier Ausgaben sind im Profil mit Originaladresse, Herausgeber, Zweck, Ausgabe und Sichtungsdatum verzeichnet.
Die [Übersicht](https://www.nato.int/en/about-us/organization/nato-structure/digital-policy-committee-dpc/nato-architecture-framework-version)
und die [Nutzungshinweise](https://www.nato.int/en/about-us/official-texts-and-resources/use-of-nato-content-and-brand)
sind zusätzliche Einstiegspunkte. Die Sammlung Architecture Body of Knowledge ist in NAF 4.1, Kapitel 1 §7.5 beschrieben.
Einzelne Bestandteile erst mit eigener Fundstelle aufnehmen. C3 und das jeweils verwendete NISP-Modell
behalten ihre eigenen Versionsstände.

Die Quellenzellen nennen v4 ohne eindeutiges Ausgabedatum. Die Ausgabe 2020.09 dient als Vergleich.
Die zweite Fundstelle je Eintrag zeigt die inhaltlich geprüfte Entsprechung in 2026.03.
Das englische Originalfeld bleibt erhalten. Bei BP-1068 fehlt die Kapitelnummer, bei BP-1106 und
BP-1263 passt die Fundstelle nicht zum Prozesszweck. BP-1340 und BP-1650 nennen APQC und NAF in
verschiedenen Feldern. Diese fünf Prozesse liefern keine automatischen Suchtreffer.
Die acht übrigen Prozesse haben je zwei deutsche und zwei englische Suchausdrücke.
Die Live-Vorschau und die hybride Suche verwenden vollständige, geprüfte Formulierungen als Hinweise.
Die Zuordnung erfordert eine passende Katalogausgabe und den Originaleintrag mit passender UUID.
Die Suchbegriffe ändern keine Vektoren oder Belege. Die Offline-Funktion `lookup` ist eine einfache
Textsuche für die Redaktion. Die Anwendung prüft zusätzlich den Satzkontext.

| Ebene | Bedeutung |
| --- | --- |
| proposed | Vorschlag ohne fachliche Bestätigung |
| derived | Interpretation aus Katalog und Prozessbeschreibung |
| source | Nachweis für genau die Richtung und den Beziehungstyp mit fixierter Ausgabe und Fundstelle |
| approved | Zusätzlich dokumentierte Prüfung mit Name und Datum |

Die elf geprüften Hypothesen bleiben abgeleitet. Etwa verlangt Kapitel 2 §2.10.1 auf Seite 30
eine nachvollziehbare Begründung von Entwürfen. Die Zuordnung einer bestimmten C3-Rolle zu
BP-1070 bleibt eine Interpretation. Die Prüfschritte für die allgemeine Veröffentlichung bleiben bestehen.

### PDF-Bestand lokal binden

Die vier PDF-Dateien liegen außerhalb des Repositories. Der folgende optionale Abruf schreibt in ein
neues Verzeichnis und meldet Größe und SHA-256 jeder Datei. Er benötigt Netzwerkzugriff auf www.nato.int.

```bash
cache="$(mktemp -d)/nato"
node "$g/collect.mjs" "$cache"
```

Für jede Ausgabe Titelblatt und Version prüfen.
Bei manueller Beschaffung
die Originaldateien als `naf4.pdf`, `naf41.pdf`, `archimate4.pdf` und `uaf4.pdf` im lokalen Archiv ablegen.
Der erste Befehl erzeugt in diesem Verzeichnis zusätzlich die nach SHA-256 benannten Dateien sowie eine neue Sperrdatei.
Der zweite liest die inhaltsadressierten Kopien und vergleicht Prüfsummen, Ausgaben und Adressen.

```bash
node "$g/catalogue.mjs" lock "$p" "$cache" "$cache/editions.json"
node "$g/catalogue.mjs" verify "$p" "$cache" "$cache/editions.json"
```

Ein Hash bindet die konkret vorliegende Ausgabe. Die Herkunft und die Auslegung prüft die Redaktion.
Ohne lokale Bindung weist `report` die vier Ausgaben als `unresolved` aus. Bei erfolgreicher Prüfung
liefert `verify` Metadaten in der Form von `publications` für die gesonderte C3-Redaktion.
Ein erneutes `lock` überschreibt keine Sperrdatei. Für ein Profil mit direkten Belegen auch bei
`build`, `report` und `check` den Pfad zur geprüften Sperrdatei nach dem Profil angeben.

## Sichten und Vorschläge

```bash
text=docs/testing/search-and-rescue/requirement.txt
node "$g/review.mjs" "$p" search "$text"
flow=$(mktemp)
node "$g/review.mjs" "$p" sequence "$text" > "$flow"
node "$g/review.mjs" "$p" inspect "$flow" L4
node "$g/review.mjs" "$p" compose "$g/example-bindings.json"
```

`inspect` akzeptiert eine gespeicherte `RequirementArchitectureView` mit `includedElements` und
`includedRelationships` oder einen typisierten Graphen. Ein Graph enthält `nodes` mit `id,type`
und `edges` mit `source,type,target`. Die Richtung zählt. Einträge in der Kandidatenprüfung,
unbestätigte Vorschläge und verworfene Elemente zählen nicht. Der C3-Adapter projiziert nur die im
Profil hinterlegten Typen und gerichteten Beziehungen. Er meldet ausgelassene Einträge.
Fehlt eine erforderliche Zuordnung, lautet das Ergebnis `inconclusive`. In diesem Fall
unterscheidet der JSON-Bericht zwischen fehlenden Zuordnungen (`unmapped`) und offenen
Beobachtungen (`unresolved`). Die UI zeigt nur bei prüfbaren, fehlenden Strukturen `gaps`.
Eine Beobachtung im Katalog oder in der Analyse ist kein Freigabestatus. Der Adapter berücksichtigt
Katalogbeziehungen und explizit verifizierte, unbedingte Pflichtbeziehungen der passenden
Richtung. Vorgeschlagene, optionale, alternative und nur über Auswirkungen erschlossene
Verbindungen bleiben außen vor.
Für eine Prüfung je Sicht den Graphen der betreffenden Sicht übergeben. Code 2 bezeichnet
eine offene oder manuell zu prüfende Sicht.

Die 47 Profileinträge verwenden Kapitel 3, Abschnitt und Druckseite als Fundort. Die Prüfausdrücke
sind projektinterne Übersetzungen der Inhalte aus Scope und Cut-out. Sie vereinfachen das
Informationsmodell. Beispielsweise werden Übergänge als Kanten und Austausche in L3 als eigene
Knoten modelliert. `observed` bedeutet, dass die abgefragten Strukturmerkmale vorkommen.
Es gibt keinen automatischen Vollständigkeits- oder Konformitätsnachweis. L2-L3 erfordert Bildprüfung.
Die zwölf Zuordnungen für sechs Sichten in den beiden älteren Modellierungsleitfäden sind Hinweise.
Insbesondere ist Serving kein automatischer Nachweis für Realisierung.

Für zusätzliche Rahmenwerke ein eigenes JSON-Profil anlegen. Die Felder `id`, `edition`, `name`,
`framework` und `publications` geben die Identität an. Die Auswahl der Prozessquellen erfolgt über
`inventoryPrefixes` und `inventoryReferences`. Ohne C3-Bezug beide Listen sowie `processes`,
`relationshipReviews` und `tasks` leer lassen. `catalogue.types` und `catalogue.relations` dürfen dann leer sein.
Eine Regel enthält Pflichtknoten, gerichtete Tripel und optionale Begriffe. Ein Schrägstrich trennt
Alternativen. `every` prüft Pfade für jede Instanz eines Typs, `acyclic` prüft ausgewählte Beziehungstypen.
Die Kennungen und die Fachbegriffe kommen aus den Daten. [Vertragstest](checks.mjs) enthält eine
kommunale Genehmigung als zweites, synthetisches Beispiel. Die Anwendung bindet das vorbereitete NAF-Profil über `ArchitectureGuidanceProfiles.DEFAULT_RESOURCE`.
Weitere Profile lassen sich separat vorbereiten und über die Kommandozeile prüfen. Ein zusätzlicher
Katalog benötigt eine eigene Freigabe und eine Zuordnung seiner Element- und Beziehungstypen.

`compose` verbindet typgleiche Platzhalter über gemeinsame Kennungen. Sämtliche Knoten und Kanten
bleiben Vorschläge. `sequence` erfasst im kontrollierten Wortlaut eine Verpflichtung pro Zeile.
Eine optionale Rolle steht in Klammern nach dem Akteur. Eine ausdrückliche Fortsetzung wie
`Danach:` erzeugt die Reihenfolge. Ausgelassene Zeilen unterbrechen die Kette.
Fachprüfung und freie Formulierungen behandelt das [SAR-Drehbuch](../../docs/testing/search-and-rescue/README.md).
