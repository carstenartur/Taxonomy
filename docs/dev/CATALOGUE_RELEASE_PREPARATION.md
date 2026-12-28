# C3-Katalog für eine Auslieferung vorbereiten

Der lokale Release-Schritt bindet die englische Arbeitsmappe, die geprüften Kataloghypothesen, die dafür verwendeten Publikationen und einen bestimmten NISP-Modellexport aneinander. Der mitgelieferte Bericht ermöglicht eine Fortschrittsanzeige auch bei einer frischen Installation ohne Beispielprojekt, Administrator-Lauf, Netzverbindung oder Sprachmodell.

Für zusätzliche Suchbegriffe, Verwendungshinweise und Ausschlüsse auf Deutsch und Englisch steht die [Vorbereitung des Suchkontexts](CATALOGUE_SEARCH_CONTEXT.md) zur Verfügung. Die Redaktion kann Modellvorschläge prüfen und vor der Auslieferung mit ihren Quellen verknüpfen.

Für den editionsübergreifenden Abgleich von Prozessquellen gibt es die [Profilprüfung für Architekturvorgaben](../../tools/architecture-guidance/README.md). Der zusätzliche Bericht unterscheidet Prozesskontext und gerichtete Belege.

## Daten für die Redaktion

1. Das vorhandene Werkzeug `inventory-catalogue-sources` liefert die Originalfelder und physischen Zeilen für alle 2.564 Einträge. Damit lassen sich gleiche Publikationsverweise über mehrere Prozesse hinweg zusammenstellen. Die Felder `Source` und `Reference` bleiben im Wortlaut erhalten.
2. Prozessbeschreibungen und Handbücher auf konkrete Eingaben, Ergebnisse und verantwortliche Rollen prüfen. Jeder verwendete Dokumentstand erhält in der Paketdatei eine ID, Titel, Ausgabe, Bezugsadresse und SHA-256. Die Hypothese referenziert die Publikations-ID mit einem genauen Fundort. Eine Publikation kann auch einen Prozess ohne eigene Quellenzelle belegen.
3. Die Original-PDFs in einem lokalen Verzeichnis unter ihrem jeweiligen SHA-256 mit der Endung `.pdf` ablegen. Die Angaben zum Bezug stehen in `publications` in der Paketdatei. Dieses Verzeichnis gehört zur Redaktion. Originaldokumente oder Modellendpunkte müssen bei der Installation nicht eingerichtet werden.

## Paket vorbereiten oder unabhängig überprüfen

Die folgenden Befehle funktionieren im Wurzelverzeichnis mit dem Projekt-JDK 25. Nach dem einmaligen Bezug der Build-Abhängigkeiten und Eingabedateien ist der Ablauf offline ausführbar. Das angegebene NISP-Modell stammt aus der [öffentlichen Ausgabe v15 / ADatP-34 Ed. N Ver. 2](https://nisp.nw3.dk/) und ist als [ArchiMate-Austauschdatei](https://archive.nisp.nw3.dk/nisp-15.0-archimate.xml) verfügbar.

```bash
./mvnw -o -pl taxonomy-tooling compile
catalogue_data=taxonomy-knowledge/src/main/resources/data
nisp_model=/pfad/zu/nisp-15.0-archimate.xml
pub_cache=/pfad/zum/publikationscache

java -Xmx160m -cp taxonomy-tooling/target/classes com.taxonomy.tooling.TaxonomyTooling \
  prepare-catalogue-release \
  "$catalogue_data/C3_Taxonomy_Catalogue_25AUG2025.xlsx" \
  "$catalogue_data/prepared-catalogue-relations-v1.json" \
  "$nisp_model" 243b44dff358ee420c0a8768f08ca1db2ab25bb52909058f992de751807de534 \
  "$pub_cache" "$catalogue_data/catalogue-release-coverage-v1.json"
```

Denselben Befehl mit `--check` am Ende in die Prüfung einer vorbereiteten Auslieferung aufnehmen. Er erzeugt die erwartete Ausgabe im Speicher, vergleicht sie bytegenau mit der eingecheckten Ressource und meldet veraltete oder fehlende Daten über einen Fehlerstatus. Ohne diese Option ersetzt ein erfolgreicher Lauf den Bericht. Ein fehlgeschlagener Abgleich erhält die bisherige Datei. Der erzeugte Bericht gelangt als reguläre Ressource in das Knowledge-JAR.

Die lokale Maven-Auslieferungsprüfung nutzt das Profil `verify-catalogue-release` und benötigt für die externen Eingaben absolute Pfade. Das Profil prüft in der Phase `verify` des Tooling-Moduls die Suchkontexte gegen beide Arbeitsmappen, den allgemeinen Abdeckungsbericht und das aus FitSM-PDF und Prüftabelle gewonnene Inventar aller FitSM-Prozesse. Für das Extrahieren der FitSM-Tabellen benötigt die Redaktion Popplers `pdftotext` auf dem Suchpfad.

```bash
./mvnw -o -pl taxonomy-tooling -Pverify-catalogue-release \
  -Dcatalogue.nisp.file="$nisp_model" -Dcatalogue.publications.dir="$pub_cache" verify
```

## Welche Arbeit tatsächlich erledigt wurde

- `processInventory` führt jeden echten BP-Code mit der physischen Zeile, der SHA-256-Prüfsumme seiner englischen Beschreibung, seinen vorhandenen Quellenfeldern und den IDs der extern belegten Publikationen an diesem Endpunkt. Eine fehlende Beschreibung hat keinen Text-Hash. Mit den zeilenbezogenen Werten lässt sich bei der nächsten Auslieferung erkennen, welche Einträge erneut zu sichten sind.
- `processesWithSourceReference` zählt Prozesse mit ausgefülltem Quellen- oder Referenzfeld. `processesWithPublicationEvidence` zählt verschiedene Prozesse, die an mindestens einer ausgelieferten Hypothese mit konkreter externer Belegstelle beteiligt sind. Eine belegte Einzelbeziehung ist keine Begutachtung sämtlicher Aussagen eines Handbuchs. Die Prüfung des Dokumenthashs identifiziert die in der Redaktion verwendete Ausgabe. Die fachliche Interpretation und die Bedeutung der Belegstelle verantwortet die Redaktion.
- `crosswalk.matches` ordnet C3-Codes über eine eindeutige UUID einem Element des NISP-Modells zu. Abweichende Titel werden sichtbar gehalten. `crosswalk.unmatched` enthält ältere Modell-UUIDs ohne aktuellen Katalogtreffer. Die Zähler zu Modellverweisen informieren über die Reichweite der Quelle. Der Abgleich erzeugt keine funktionalen Katalogbeziehungen aus gemeinsam referenzierten Modellen, ähnlichen Namen oder Profilmitgliedschaften.
- `processesWithoutPublicationEvidenceByWorkbookLabel` gruppiert die noch offenen Prozesscodes unter ihrem Publikationsverweis bzw. dem Originalwert von `Source`, falls keine `Reference` vorliegt. Gleiche Bezeichnungen lassen sich gemeinsam abarbeiten. Die Liste `processesWithoutPublicationEvidenceOrSourceReference` zeigt, wo weitere Quellen recherchiert werden müssen.
- Der Bericht ist reproduzierbar. Er enthält weder Tageszeit noch lokale Pfade. Änderungen an der geprüften Arbeitsmappe, der Paketdatei oder dem externen Modell ergeben einen anderen Eingabefingerabdruck. Geänderte oder fehlende Publikationen, uneindeutige IDs und nicht zum Workbook passende Endpunkte beenden den Lauf mit einem Fehler.

## Standard-Ranglisten mitliefern und verifizieren

Der Release-Audit berechnet die rein lexikalische Suche mit dem produktiven Lucene-Planer für die zweisprachige und die englische Arbeitsmappe. Jede Rangliste enthält sechs Ziele je zulässigem Ausgangselement (1.493 × 6 = 8.958 gerichtete Paare). Der Tabellenkopf der Rangliste bindet die Eingabedaten der Suche und den Inhalt über Prüfsummen. Eine auf einzelne Quellwurzeln eingeschränkte Auswahl kann dieselbe Reihenfolge verwenden.

Der vollständige Prüfplan ergänzt für jedes rangierte Paar die englischen Namen, den Rang, den Prüfstatus und bei belegten Beziehungen den Beziehungstyp. Die Quelle für `SUPPORTED` ist die versionierte Paketdatei. `INSUFFICIENT_EVIDENCE` setzt eine protokollierte Einzelprüfung für genau diese Richtung voraus. `UNADJUDICATED` bezeichnet einen redaktionell offenen Kandidaten. Der Rang allein begründet keine fachliche Entscheidung.

| Arbeitsmappe | Paare im Plan | Paketvorschläge im Plan | Beleg unzureichend | Offen |
| --- | ---: | ---: | ---: | ---: |
| Zweisprachig | 8.958 | 325 | 788 | 7.845 |
| Englisch | 8.958 | 311 | 437 | 8.210 |

Das Paket selbst enthält 535 Hypothesen über beide Sprachfassungen hinweg. 169 davon liegen in beiden Ausgaben außerhalb der jeweils sechs Ränge. Ändert sich nur dieser Teil des Pakets, ändern sich die Prüfsummen in den beiden JSON-Indizes, während die TSV-Tabellen gleich bleiben.

### Nach einer redaktionellen Änderung

1. Paket und Prüfprotokoll fertigstellen. Bei einer Änderung der Katalogausgabe oder des Planers zuerst die beiden lexikalischen Ranglisten erneuern. Der Audit schreibt sie mit `-Dcatalogue.generateRankings=true` unter `taxonomy-knowledge/target/catalogue-coverage/candidate-ranks/`. Für diesen Erzeugungslauf auch `-Dcatalogue.generateReviewPlans=true` setzen. Die geprüften Ränge in `taxonomy-knowledge/src/main/resources/data/candidate-ranks/` übernehmen. Anschließend den Prüfplan gegen die jetzt installierten Ränge erzeugen. Bei einer rein redaktionellen Änderung können die vorhandenen Ranglisten verwendet werden.
2. Beide Prüfpläne und die zugehörigen SHA-256-Manifeste mit dem folgenden Befehl erzeugen.
3. Die vier Dateien prüfen und als Ressourcen in das Knowledge-Modul übernehmen. Pro Arbeitsmappen-SHA entstehen eine TSV-Datei mit den 8.958 Einzelentscheidungen bzw. offenen Paaren und eine JSON-Datei mit Zählern und Prüfsummen. Bei jeder Sprachfassung muss die Summe der drei Statuszähler die Zahl der Planpaare ergeben.
4. Den normalen Audit ohne Erzeugungsschalter ausführen. Er berechnet die Ränge erneut, prüft die tatsächlichen Kanten und Belege und vergleicht beide ausgelieferten Tabellen und Manifeste mit den reproduzierten Ressourcen.

Die Befehle für die Schritte 2 bis 4 im Wurzelverzeichnis lauten gemeinsam

```bash
./mvnw -o -pl taxonomy-knowledge -am -Dtest=BundledCatalogueCoverageAudit \
  -Dsurefire.failIfNoSpecifiedTests=false -Dcatalogue.generateReviewPlans=true test

plan_output=taxonomy-knowledge/target/catalogue-coverage/candidate-review
plan_resources=taxonomy-knowledge/src/main/resources/data/candidate-review
mkdir -p "$plan_resources"
cp "$plan_output"/*.tsv "$plan_output"/*.json "$plan_resources"/

./mvnw -o -pl taxonomy-knowledge -am -Dtest=BundledCatalogueCoverageAudit \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Der Prüfplan wird unter `GET /api/admin/catalogue-relations/preparations/release/plan` als TSV angeboten. Das JSON-Manifest bindet den SHA-256 der aktiven Arbeitsmappe, der Paketdatei, des redaktionellen Prüfprotokolls, der zugehörigen lexikalischen Rangliste und der Plan-TSV. Beim Laden prüft die Anwendung diese Bindungen und die Statuszähler. Fehlt ein passender, intakter Plan, liefert der Download HTTP 404. Der Plan ist damit offline abrufbar und beschreibt den Auslieferungsstand.

Eine Installation kann mit passender Quellauswahl und sechs Kandidaten je Ausgangselement die mitgelieferten Ränge verwenden. Bei abweichenden Suchdaten, einer anderen Kandidatenzahl oder aktiven Embeddings berechnet sie die Kandidaten erneut. Der lokale Fortschritt einer solchen Vorbereitung wird separat gespeichert.

## Entscheidungen mit unzureichendem Katalogbeleg

Die Redaktion protokolliert die Richtung, beide Originalfelder, die wörtlichen Auszüge und die Begründung in `taxonomy-knowledge/src/main/resources/catalogue-relations/editorial-review.tsv`. Die normale Auslieferungsprüfung prüft diese Auszüge an beiden Arbeitsmappen und gleicht positive Entscheidungen mit den ausgelieferten Hypothesen ab. Der Administrator kann die TSV-Datei im Abschnitt zur Katalogvorbereitung herunterladen.

Beim Anlegen eines GUI-Laufs berücksichtigt die Anwendung die dokumentierte Einzelprüfung für genau diese Richtung und diese Katalogtexte. Ausgesparte positive und unzureichend belegte Paare erhalten getrennte Zähler. Die Option zur erneuten lokalen Prüfung nimmt sie wieder in die Warteschlange auf. Bestehende REST-Clients können `skipPublished` und `skipInsufficientEvidence` unabhängig setzen. Fehlende Schalter haben den Wert `false`. Eine gespeicherte Vorbereitung behält ihre eigene Liste. Neue Erkenntnisse lassen sich mit der nächsten Katalogausgabe aufnehmen.

Die FitSM-Prüftabelle dokumentiert für jede Eingabe und Ausgabe die Zuordnung als vollständig, teilweise oder offen. Bei einer Teilzuordnung benennen die deutschen und englischen Begründungen den belegten Teil und die Grenze der Aussage. Die redaktionelle Begründung und die Seitenangabe werden im FitSM-Download mitgeliefert.
