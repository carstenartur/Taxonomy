# Architekturbeurteilung der NAF-Erweiterung

Stand des Vergleichs sind `main` bei `3dea2a9` und der erste Entwurf bei `77c116d`.
Die folgende Empfehlung betrifft die Integration der Prüfungen. Die vorhandenen Fachmodule
reichen dafür aus. Eine Migration des gesamten Systems oder ein zusätzlicher Dienst ist nicht erforderlich.

## Reichweite des Adapters

Die vorbereitete C3-Datei enthält 535 Beziehungshypothesen. Als technische Probe wird jede
einmal mit ihren vorhandenen Endpunkten und dem Beziehungsnamen durch die Abbildung geschickt.
Der Test setzt dafür die Herkunft synthetisch auf Katalog. Er ändert weder den Freigabestatus
noch die gespeicherte Architektur. Er misst, welche Strukturen der Adapter ausdrücken kann.

| Abbildung | Vorher | Nach Korrektur |
| --- | ---: | ---: |
| Rolle führt Prozess aus | 75 | 75 |
| Dienst hängt von Dienst ab | 0 | 37 |
| Dienst trägt zur Fähigkeit bei | 0 | 4 |
| Summe abbildbarer Beziehungen | 75 | 116 |
| Im Standardkatalog verbotene Typkombinationen im Profil | 2 | 0 |

Die Abbildungen BP SUPPORTS CP und CP DEPENDS_ON CP waren im
[Standardmetamodell](../../taxonomy-dsl/src/main/java/com/taxonomy/dsl/validation/RelationMetamodel.java)
unzulässig. Das Profil verwendet für Beiträge zu Fähigkeiten jetzt FULFILLS von CI oder CR nach CP.
Der [Java-Vertragstest](../../taxonomy-app/src/test/java/com/taxonomy/composition/architecture/GuidanceCatalogueTest.java)
prüft die ausgelieferte Ressource gegen die Standarddefinition. Bei Sonderkatalogen ist die zum
gewählten Stand gehörende Katalogdefinition maßgeblich.

Bei der technischen Probe ist C1-S1 die einzige der 47 Sichten, für die alle abgefragten
Strukturmerkmale gemeinsam beobachtbar sind. Für 45 reichen die abbildbaren Begriffe und
Verbindungen nicht aus. L2-L3 bleibt manuell. Das ist keine Bewertung einer Nutzerarchitektur.
Der kontrollierte SAR-Text liefert einen eigenen Graphen mit Akteuren und Kontrollflüssen.
Ein Erfolg dort sagt nichts über die L4-Abdeckung der produktiven C3-Analyse aus.

## Empfohlene Änderungen in dieser Reihenfolge

1. **Serverseitig prüfen.** Ein reiner Prüfkern in `taxonomy-architecture` erhält den
   ausgewählten Graphen, seine Herkunft, den Vollständigkeitsstatus und ein unveränderliches Profil.
   Die bestehenden [Pfadprüfungen](../../taxonomy-architecture/src/main/java/com/taxonomy/architecture/service/ArchitecturePatternService.java)
   und die [Lückenanalyse](../../taxonomy-architecture/src/main/java/com/taxonomy/architecture/service/ArchitectureGapService.java)
   bieten Vorbilder für die Bindung an einen Commit und die Filterung akzeptierter Beziehungen.
   Statt nur einen zusätzlichen Schritt im normalen Ablauf einzuhängen, die gemeinsame Ausgabe von
   [build und buildFromEvidence](../../taxonomy-architecture/src/main/java/com/taxonomy/architecture/service/RequirementArchitectureViewService.java)
   abdecken. Eine fehlende Typabbildung, eine unvollständige Quelle und eine belegte Lücke bleiben
   verschiedene Befunde. Analysen können Vorschläge liefern. Nur der ausgewählte, akzeptierte
   Modellstand kann eine Entscheidung über eine Modellpflicht tragen.
2. **Bestehende Informationen nutzen.** Profile und Herkunftsnachweise in `taxonomy-knowledge`
   halten und mit `taxonomy-tooling` gegen Ausgaben und Katalogversionen prüfen.
   Die Beziehungen für L4 aus nachgewiesenen Zuständigkeiten und Ablaufbeziehungen ableiten.
   Dafür bietet [FunctionalDesign](../../taxonomy-domain/src/main/java/com/taxonomy/dto/FunctionalDesign.java)
   bereits Schritte, Akteure, Rollen und Übergaben. Eine Datenübergabe allein legt keine
   Kontrollreihenfolge fest. Eine unbestätigte Rolle bleibt offen. Der kleine Textparser dient
   nur kontrollierten Eingaben. Freigegebene Suchbegriffe und Muster über die vorhandene
   Katalogvorbereitung in die Suche übernehmen. Das jetzige Browserprofil verändert die
   Kandidatensuche und die Modellaufrufe der Anwendung nicht.
3. **Prüfstand erhalten.** `taxonomy-portfolio` bindet das Prüfergebnis an Snapshot, Commit,
   Katalogfingerabdruck, Profilversion und Prüfsumme. `taxonomy-reporting-api` transportiert
   genau diesen Befund an Browser und Dateiexporte. Spätere Änderungen einer Regel dürfen
   alte Berichte nicht stillschweigend neu bewerten. Eine erneute Prüfung erzeugt einen neuen
   Befund. Diese Aufteilung folgt der [Architekturentscheidung 0003](../../docs/adr/0003-server-authoritative-architecture-workbench.md)
   und den [Modulgrenzen](../../docs/en/MODULE_BOUNDARIES.md).

Abnahmekriterien für die Migration sind ein gültiger und ein umgekehrter Dienstbeitrag, ein
unvollständiger L4-Entwurf, eine getrennt gespeicherte Alternative, ein Profilwechsel bei
geöffnetem Altstand und identische Befunde in Analyse, Bericht und Export. Eine strikte
ADMBw-Ausgabe muss ihre eigenen Prüfungen unverändert bestehen.

## Wiederholbare Prüfungen

Im Projektstamm mit vorbereiteten lokalen Abhängigkeiten ausführen.

```bash
node tools/architecture-guidance/catalogue.mjs check tools/architecture-guidance/profiles/naf41.json
node tools/architecture-guidance/test.mjs
./mvnw -o -pl taxonomy-app -am -Dtest=GuidanceCatalogueTest -Dsurefire.failIfNoSpecifiedTests=false test
node --test tools/architecture-guidance/browser.test.mjs
```

Der Browserfall lädt die produktiven Skripte und das generierte Profil unter einem Kontextpfad.
Er prüft den erneuten Abruf nach einem Fehler, die Auswahl, die manuelle Sicht und den Wechsel
zu einer historischen Kandidatenprüfung. Die Testseite ersetzt die Serverantwort und das übrige
Seitenlayout. Die vollständige Oberfläche benötigt zusätzlich einen Lauf mit der Anwendung.
PDF-Bindung und Produktvergleich sind in der [Redaktion](README.md) und im
[SAR-Drehbuch](../../docs/testing/search-and-rescue/README.md) beschrieben.
