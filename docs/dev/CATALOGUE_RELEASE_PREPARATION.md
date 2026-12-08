# C3-Katalog für eine Auslieferung vorbereiten

Der lokale Release-Schritt bindet die englische Arbeitsmappe, die geprüften Kataloghypothesen, die dafür verwendeten Publikationen und einen bestimmten NISP-Modellexport aneinander. Der mitgelieferte Bericht ermöglicht eine Fortschrittsanzeige auch bei einer frischen Installation ohne Beispielprojekt, Administrator-Lauf, Netzverbindung oder Sprachmodell.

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

Die lokale Maven-Auslieferungsprüfung nutzt das Profil `verify-catalogue-release` und benötigt für die externen Eingaben absolute Pfade. Das Profil vergleicht sowohl den allgemeinen Abdeckungsbericht als auch das aus FitSM-PDF und Prüftabelle gewonnene Inventar aller FitSM-Prozesse in der Phase `verify` des Tooling-Moduls. Für das Extrahieren der FitSM-Tabellen benötigt die Redaktion Popplers `pdftotext` auf dem Suchpfad.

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

Der Release-Audit berechnet die lexikalische Suche für die zweisprachige und die englische Arbeitsmappe. Bei sechs Kandidaten je zulässigem Ausgangselement enthält jede Tabelle die 8.958 Zielcodes in ihrer Suchreihenfolge. Für jede Wurzel gilt dieselbe Reihenfolge auch bei einer auf diese Wurzel beschränkten Quellauswahl. Der Tabellenkopf bindet die Eingabedaten der Suche, das Metamodell, die Planerversion, die Lucene-Version und den Tabelleninhalt über Prüfsummen.

Im normalen Prüflauf berechnet der produktive Lucene-Planer beide Listen neu. Der Audit vergleicht die Ressourcen bytegenau und prüft an den resultierenden Paaren auch Richtung, zugelassene Typen, Reihenfolge und die für die Wiederverwendung maßgeblichen Fingerabdrücke.

```bash
./mvnw -o -pl taxonomy-knowledge -am -Dtest=BundledCatalogueCoverageAudit \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Bei einer neuen Katalogausgabe zunächst mit `-Dcatalogue.generateRankings=true` laufen lassen. Der Audit legt beide Dateien unter `taxonomy-knowledge/target/catalogue-coverage/candidate-ranks/` ab. Nach Prüfung in `taxonomy-knowledge/src/main/resources/data/candidate-ranks/` übernehmen und den normalen Prüflauf wiederholen. Die Tests des hier untersuchten Katalogstands nennen auch die erwartete Zahl der Kandidaten. Bei einer geänderten Arbeitsmappe die neue Gesamtzahl und die Überschneidungen fachlich prüfen und diese Erwartungen aktualisieren.

Eine Installation liest die vorbereiteten Ränge beim ersten passenden lokalen Vorbereitungslauf. Bei anderen Suchdaten, einer anderen Kandidatenzahl oder aktiven Embeddings berechnet sie die Kandidaten mit dem bestehenden Verfahren. Fingerabdrücke für lokale Entscheidungen stammen immer aus dem jeweils erfassten Katalog.

## Entscheidungen mit unzureichendem Katalogbeleg

Die Redaktion protokolliert die Richtung, beide Originalfelder, die wörtlichen Auszüge und die Begründung in `taxonomy-knowledge/src/main/resources/catalogue-relations/editorial-review.tsv`. Die normale Auslieferungsprüfung prüft diese Auszüge an beiden Arbeitsmappen und gleicht positive Entscheidungen mit den ausgelieferten Hypothesen ab. Der Administrator kann die TSV-Datei im Abschnitt zur Katalogvorbereitung herunterladen.

Beim Anlegen eines GUI-Laufs berücksichtigt die Anwendung die dokumentierte Einzelprüfung für genau diese Richtung und diese Katalogtexte. Ausgesparte positive und unzureichend belegte Paare erhalten getrennte Zähler. Die Option zur erneuten lokalen Prüfung nimmt sie wieder in die Warteschlange auf. Bestehende REST-Clients können `skipPublished` und `skipInsufficientEvidence` unabhängig setzen. Fehlende Schalter haben den Wert `false`. Eine gespeicherte Vorbereitung behält ihre eigene Liste. Neue Erkenntnisse lassen sich mit der nächsten Katalogausgabe aufnehmen.

Die FitSM-Prüftabelle dokumentiert für jede Eingabe und Ausgabe die Zuordnung als vollständig, teilweise oder offen. Bei einer Teilzuordnung benennen die deutschen und englischen Begründungen den belegten Teil und die Grenze der Aussage. Die redaktionelle Begründung und die Seitenangabe werden im FitSM-Download mitgeliefert.
