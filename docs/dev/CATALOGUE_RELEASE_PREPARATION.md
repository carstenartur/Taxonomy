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
