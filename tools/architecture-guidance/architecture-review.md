# Architekturbeurteilung der NAF-Erweiterung

Die technische Vergleichsprobe bezieht sich auf `main` bei `3dea2a9` und den ersten Entwurf bei
`77c116d`. Die Umsetzung baut auf dem Arbeitszweig bei `7c13180` auf und verwendet die bestehenden
Fachmodule.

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

## Umsetzung und Verantwortung

1. **Architektur prüfen.** [GuidanceEvaluator](../../taxonomy-architecture/src/main/java/com/taxonomy/architecture/service/GuidanceEvaluator.java)
   prüft typisierte, gerichtete Pfade, Alternativen, Bedingungen je Instanz und Zyklen.
   [GuidanceProjection](../../taxonomy-architecture/src/main/java/com/taxonomy/architecture/service/GuidanceProjection.java)
   trennt die Analyse vom vorgeschlagenen Fachentwurf. Unbestätigte, bedingte und alternative
   Beziehungen tragen keinen Pflichtnachweis. Auslassungen und fehlende Typabbildungen begrenzen
   die Aussagekraft. `GAPS` setzt für einen fehlenden Beleg eine vollständige, abbildbare Projektion voraus.
   `OBSERVED` bezieht sich ausschließlich auf die sichtbaren Strukturmerkmale.
   `build` und `buildFromEvidence` verwenden dieselbe Auswertung. Nach der endgültigen Auswahl
   werden im lokalen und im verteilten Ablauf Status und Fachentwurf berücksichtigt.
   Die spätere Vervollständigung einer Projektanalyse verwendet den festgehaltenen Katalogfingerabdruck
   nur bei unverändertem Eingabegraphen, Profil und Prüfer. Abgeschlossene Wiederholungen lesen den vorhandenen Stand.
2. **Wissen wiederverwenden.** Die [Vorverarbeitung](prepare.mjs) bindet das Profil an die Arbeitsmappe,
   den Freigabebericht und den Fingerabdruck der gerichteten Katalogdefinition. Das Knowledge-Modul
   liefert dieselbe Ressource an Suche und Prüfung.
   [ArchitectureGuidanceProfiles](../../taxonomy-knowledge/src/main/java/com/taxonomy/catalog/snapshot/ArchitectureGuidanceProfiles.java)
   wählt den gespeicherten oder aktuell gebundenen Katalog und prüft dessen Herkunft. Die Auswertung
   erhält nur den Fingerabdruck. Bei einem Wechsel des Live-Katalogs während der Auswertung verwirft
   der Dienst das Ergebnis. Gespeicherte Analysen greifen dabei nie auf den Live-Katalog zu.
   Die drei zusätzlichen Verwendungen des Prüfdienstes im lokalen Analysepfad, im verteilten Abschluss
   und in der Spring-Konfiguration sind in der [Abhängigkeitsprüfung](../../.github/architecture-dependency-baseline.json)
   erfasst. Der Prüfdienst verwendet aus dem Katalogmodul nur den Profildienst und den gespeicherten Wurzelknoten
   mit seinen Herkunftsdaten.
   Die Suche nutzt acht geprüfte Prozessidentitäten
   und 32 Suchausdrücke, einschließlich der zugehörigen Quellen. Die 11 abgeleiteten Beziehungen
   bleiben Hypothesen. Die Anwendung übernimmt belegte Akteure aus quellgebundenen Funktionsschritten.
   Ein Rollenname und eine Objektübergabe begründen weder eine Rollenzuweisung noch eine Reihenfolge.
   Passende Platzhalter und bereits verwendete Bausteine liefern Vorschläge. Die Redaktionswerkzeuge
   behalten ihren eigenen JavaScript-Parser. Im Produkt prüft der Java-Fachentwurf jede ausdrückliche
   Schrittfolge anhand der Originalzeilen. Nur Schritte der Herkunft `EXPLICIT` dürfen mit `follows`
   einen unmittelbaren Vorgänger nennen. Jede explizite Rolle bleibt an ihren jeweiligen Akteur gebunden.
   Die L4-Projektion verwendet dafür die Prüferkennung `structural-v2`. Der Kontrollfluss bleibt ein
   Vorschlag und wird nicht als Datentransfer oder bestätigte Katalogbeziehung gespeichert.
3. **Prüfstand erhalten.** [ArchitectureGuidance](../../taxonomy-domain/src/main/java/com/taxonomy/dto/ArchitectureGuidance.java)
   hält Profilkennung, Ausgabe, Profil- und Eingabehash, Katalogfingerabdruck, Prüferkennung, Fundstellen,
   Befunde und Herkunft fest. Projekt, Snapshot, Modellstand und Commit bleiben in der vorhandenen
   Analyse- und Berichtshülle. Die Portfolio-Persistenz speichert das Ergebnis auch komprimiert.
   `taxonomy-reporting-api` transportiert die Aufnahme. Der Browser liest sie ohne Abruf neuer Regeln.
   PDF, Word, HTML, Markdown und Tabellen übernehmen die gespeicherten Angaben im jeweiligen Berichtsumfang.
   Bei Diagrammausgaben wird die Auswahl nach Text, Knoten, gerichteten Beziehungen und ihren Belegen
   abgeglichen. Der Prüfstand einer vollständigen Analyse gilt nicht für einen gefilterten Ausschnitt.

Die Prüfung ist beratend. Die Freigabe des ausgewählten Modellstands und die strikte ADMBw-Validierung
bleiben eigenständige Schritte. Diese Aufteilung folgt der
[Architekturentscheidung 0003](../../docs/adr/0003-server-authoritative-architecture-workbench.md)
und den [Modulgrenzen](../../docs/en/MODULE_BOUNDARIES.md).

## Von einer Anforderung zur Prüffrage

Für die Live-Vorschau die Architekturbausteine einschalten. Ein Beispiel für eine einzelne Anforderung lautet
„Zwei berechtigte Mitglieder müssen im Lesesaal Chatnachrichten austauschen.“
Ohne passenden Katalogbaustein schlägt Taxonomy Senden, Empfangen, Antworten und Lesen der Antwort vor.
Die Prüffrage führt zur Fundstelle. Wer beginnt den Austausch? Wer antwortet? Wie erkennt man, dass
die Antwort zu diesem Gespräch gehört? Diese Angaben lassen sich in der Anforderung ergänzen.

Die [Ablaufmuster](../../taxonomy-analysis/src/main/java/com/taxonomy/analysis/usecase/SourceWorkflow.java)
erkennen ausgewählte deutsche und englische Formulierungen zu Sitzungsbeginn, Nachrichtenaustausch,
gemeinsamer Bearbeitung und Zugriffsverboten. Für jedes Verbot bleiben die genannten Objekte und die jeweils
verbotenen Handlungen getrennt. Unklare Bezüge, Alternativen und Bedingungen können dazu führen,
dass die Vorschau leer bleibt. Die Beispiele decken einen begrenzten Wortschatz ab.

Im Fachentwurf kennzeichnet `PATTERN` einen lokalen Vorschlag. Die Reihenfolge der Liste, eine Rolle und das
erneute Öffnen eines gespeicherten Dokuments müssen fachlich geprüft werden. Der L4-Prüfer übernimmt daraus
keine Aktivitäten, Zuständigkeiten oder Kontrollflüsse. Ausdrückliche Schrittfolgen und passende
Katalogabläufe auf derselben Textstelle haben Vorrang. Die Prüffragen bleiben im gespeicherten Entwurf
und im Architekturfragebogen an den Originaltext gebunden. Bei der Fortsetzung einer Modellanalyse
zählen sie nicht als bereits erhaltene Modellantwort.

### Aufzählungen und Reihenfolgen prüfen

„Vor der Abnahme müssen Version und Prüfsumme identifiziert werden.“ ergibt zwei Prüfpunkte mit
demselben Geltungsbereich. Die Vorschau zeigt beide Objekte unter einer gemeinsamen Fundstelle.
Im Fachentwurf lässt sich über den Objektnamen gezielt zur Prüfsumme wechseln. Erst die zugehörigen
Nachweise erlauben eine Aussage über den Stand der Abnahme.

Die [Liste der Begriffe](../../taxonomy-analysis/src/main/resources/catalogue/fragments/review-lists-v1.json)
enthält deutsche und englische Fachwörter, Rollen und Rückfragen. Die
[Auswertung](../../taxonomy-analysis/src/main/java/com/taxonomy/analysis/usecase/ReviewList.java)
prüft jeweils den vollständigen Satz und alle Listeneinträge. Sie unterscheidet modellierte Phasen,
Abhängigkeiten, Versionsnachweise und Migrationsdokumentation von Prüfungen nach einem Neustart
und der eigentlichen Wiederherstellung. Unbekannte Objekte oder Alternativen lassen die Liste offen.
Ein bereits zugeordneter Wiederanlaufbaustein bleibt bei passenden Phasen als Herkunft erhalten.

Eine Liste allein liefert keine Reihenfolge. In „Die Leitung muss den Wechsel freigeben. Danach muss
der Betrieb den Dienst starten.“ bezeichnet „Danach“ ausdrücklich den Vorgänger. Bei kurzen, eindeutig
formulierten Pflichten in einem Absatz kann Taxonomy diesen Bezug erhalten. Der Bezug beschreibt
die Reihenfolge. Ob ein bestimmtes Objekt übergeben wird, muss separat belegt werden.

## Wiederholbare Prüfungen

Im Projektstamm mit vorbereiteten lokalen Abhängigkeiten ausführen.

```bash
node tools/architecture-guidance/catalogue.mjs check tools/architecture-guidance/profiles/naf41.json
node tools/architecture-guidance/test.mjs
./mvnw -o -pl taxonomy-app,taxonomy-tooling,taxonomy-reporting,taxonomy-portfolio -am \
  -Dtest=GuidanceCatalogueTest,GuidanceProjectionTest,GuidanceEvaluatorTest,ArchitectureSearchTermsTest,ArchitectureHybridSearchTest,GuidanceSnapshotTest,GuidanceExportTest,CatalogueReleasePreparationTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -o verify
./mvnw -o -pl taxonomy-tooling -am test -Dtest=JavascriptContractTest \
  -Dsurefire.failIfNoSpecifiedTests=false -Dtaxonomy.javascript.mode=browser \
  -Dtaxonomy.javascript.sources=.github/scripts/architecture-guidance.browser.test.mjs
```

Der Browserfall lädt die produktiven Skripte unter einem Kontextpfad und verwendet eine gespeicherte
Testantwort. Er prüft für Deutsch und Englisch die Tastaturbedienung, verschiedene Sichten, die
Profilversion und das Ausblenden bei historischen Ergebnissen ohne Befund und bei der Kandidatenprüfung.
Ein vollständiger Durchlauf benötigt zusätzlich die gestartete Anwendung.
PDF-Bindung und Produktvergleich sind in der [Redaktion](README.md) und im
[SAR-Drehbuch](../../docs/testing/search-and-rescue/README.md) beschrieben.
