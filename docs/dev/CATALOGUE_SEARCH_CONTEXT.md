# C3-Suchbegriffe und Ausschlüsse vorab prüfen

Die Redaktion kann die zweisprachigen Suchhinweise in [catalogue-search-context-v1.json](../../taxonomy-knowledge/src/main/resources/data/catalogue-search-context-v1.json) mit einem leistungsfähigen Modell vorbereiten. In einer Installation verwendet die Suche das geprüfte Paket lokal. Die hier beschriebene Vorbereitung findet vor der Auslieferung statt. Die [Aufbereitung gerichteter Beziehungen](PREPARED_CATALOGUE_RELATIONS.md) hat ein eigenes Prüfverfahren. Ein Suchbegriff ist kein Beleg für eine fachliche Abhängigkeit.

## Eingaben und Vorschläge vorbereiten

Die Befehle laufen vom Wurzelverzeichnis mit dem Projekt-JDK 25. Für den Offline-Build müssen die Maven-Abhängigkeiten bereits lokal vorliegen. Das Beispiel verwendet einen neuen Arbeitsordner unter `taxonomy-tooling/target`.

```bash
./mvnw -o -pl taxonomy-tooling compile
data=taxonomy-knowledge/src/main/resources/data
work=taxonomy-tooling/target/context-review
context_tool() {
  java -Xmx200m -cp taxonomy-tooling/target/classes com.taxonomy.tooling.TaxonomyTooling \
    prepare-catalogue-context "$1" "$data" "${@:2}"
}

context_tool check
context_tool plan "$work" redaktionsmodell CR-1004,UA-1074
```

`check` prüft die SHA-256-Werte beider Arbeitsmappen, Kennungen, Titel, UUIDs und Suchfelder. `plan` erzeugt zu 1 bis 256 bisher im Kontextpaket fehlenden Katalogcodes je einen lesbaren Auftrag. Die Modellkennung muss zum eingesetzten Endpunkt passen. Das Werkzeug übernimmt ausschließlich Code, UUID, Titel und Beschreibung aus dem Katalog, einschließlich vorhandener deutscher Übersetzungen. Es liest keine Projektanforderungen oder Organisationsdaten. Die vollständigen Nachrichten liegen je Knoten in `CODE.request.json`. Vor der Weitergabe das gewünschte Modell, die Freigabe der Katalogdaten und den Umfang der Aufträge prüfen.

## Optional mit einem Modell ausführen

Nur `generate` nimmt Kontakt zum angegebenen Endpunkt auf. Der folgende Aufruf setzt einen lokalen, mit Chat Completions kompatiblen Dienst voraus. Für entfernte Dienste muss die vollständige URL HTTPS verwenden. Der optionale Bearer-Token kommt aus der Umgebungsvariable `TAXONOMY_CONTEXT_TOKEN`.

```bash
export TAXONOMY_CONTEXT_COMPLETIONS_URL=http://127.0.0.1:8000/v1/chat/completions
context_tool generate "$work" 2
```

Ein Aufruf sendet höchstens das angegebene Budget von 1 bis 16 Anfragen mit jeweils maximal 768 angeforderten Ausgabetokens. Eine Anfrage ist auf 16 KiB, eine Antwort auf 64 KiB begrenzt. Es gibt keine automatische Weiterleitung. Bereits vorhandene Antworten werden übersprungen. Für einen getrennten Inferenzrechner lassen sich die Aufträge auch einzeln verarbeiten und die vollständigen Antwortobjekte als `CODE.response.json` zurückkopieren. Die folgenden Schritte bleiben offline.

## Fachlich prüfen und zur Veröffentlichung vorbereiten

```bash
context_tool review "$work"
```

Das Werkzeug zeigt je Knoten Code, Prüfwert, Tabellenblatt, Zeile, Originalauszug und Vorschlag an. `PENDING` kennzeichnet noch fehlende Antworten. Bei `INVALID` die Antwort und die Vorgaben in der Anfrage prüfen. Ein geänderter Auftrag, eine abgeschnittene Antwort, ein fremder Katalogcode oder ein erfundener Originalauszug verhindern die Freigabe des betreffenden Vorschlags. Gültige Antworten können einzeln in die Auswahl übernommen werden.

Die Redaktion prüft die Bedeutung in beiden Sprachen, einschließlich typischer Verwechslungen und Negationen. Beispielsweise soll eine Anmeldung am Benutzerkonto die Authentisierung finden. Eine postalische Anmeldung zu einer Tagung soll keinen IT-Dienst auslösen. Eine explizit ausgefallene E-Mail-Abhängigkeit darf im Notbetrieb keine verfügbare Funktion begründen. Jede positive Formulierung braucht ein Gegenbeispiel. Die Prüfung eines wörtlichen Auszugs bestätigt allein das Vorkommen im Quelltext.

Nach der Prüfung in `$work/approved.tsv` nur die angenommenen Vorschläge eintragen. Jede Zeile enthält drei durch Tabulatoren getrennte Spalten ohne Kopfzeile.

| Spalte | Inhalt |
|---|---|
| 1 | Katalogcode aus der Ausgabe von `review` |
| 2 | Der dort angezeigte SHA-256-Prüfwert über die Prüfsummen von Kontextdatei, Auftrag und Antwort |
| 3 | Name oder Kürzel der prüfenden Person |

```bash
context_tool stage "$work"
git diff --no-index "$data/catalogue-search-context-v1.json" "$work/staged-catalogue-search-context-v1.json"
```

`stage` prüft die Eingaben nochmals und erzeugt eine separate Paketdatei sowie `editorial-review.json` mit Prüfperson, Modellkennung, Auszügen und Prüfsummen. Eine Freigabe gilt nur für die geprüften Bytes. Die Kennung der prüfenden Person wird dokumentiert, eine Signaturprüfung findet nicht statt. Die Modellkennung stammt aus der Antwort des Dienstes. Das Werkzeug prüft ihre Übereinstimmung mit dem Auftrag, kann aber die tatsächliche Modellausführung nicht attestieren. `git diff --no-index` meldet Unterschiede mit Status 1.

Die Redaktion bewahrt Auftrag, Antwort und Prüfprotokoll zusammen auf. Sie übernimmt das Paket nach der Sichtprüfung in die Knowledge-Ressource und prüft die Änderung über die [Release-Vorbereitung](CATALOGUE_RELEASE_PREPARATION.md). Das Werkzeug überschreibt weder das ausgelieferte Paket noch ein bestehendes Prüfergebnis. Die automatisierten Tests verwenden einen lokalen HTTP-Testserver mit synthetischen Antworten.

```bash
context_tool check
./mvnw -o -pl taxonomy-tooling -Dtest=CatalogueContextPreparationTest test
./mvnw -o -pl taxonomy-knowledge -am -Dtest='*Catalogue*Preview*Test,*Catalogue*Context*Test,CatalogueSearchVocabularyTest' \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

## Suchhinweise aus Architekturvorgaben

Die [Profilvorbereitung](../../tools/architecture-guidance/README.md) erzeugt auch den Suchindex in der gemeinsamen Knowledge-Ressource. Die Vorschau und die hybride Suche verwenden vollständige deutsche oder englische Ausdrücke aus `search`. In der Vorschau zählt der längste passende Ausdruck je Prozess mit dem Referenzgewicht 0,74 bezogen auf die Wortzahl der Eingabe. Die hybride Suche berücksichtigt den Prozess einmal in der lexikalischen Rangliste, auch ohne lokales Embedding. Ein direkter Codeabruf behält Vorrang.

Das Profil muss zur englischen Originalausgabe und zur Standarddefinition passen. Die freigegebene zweisprachige Ausgabe ist über das vorhandene Katalogmanifest gebunden. Für jeden Treffer müssen Katalogcode, Wurzel, UUID und beide ursprünglichen Quellenfelder übereinstimmen. Nur die Zustände `supported` und `context` sind zugelassen. Die Prüfung verwendet dieselben bejahenden Teilsätze wie die Kandidatenprüfung. Andere Fassungen und ungeklärte Zuordnungen liefern keine zusätzlichen Treffer. Die reguläre Suche bleibt verfügbar.

Die Fundstelle steht in den Hinweisen für die Kandidatenprüfung. Eine Suchhilfe allein belegt keine Anforderung, Rolle oder Beziehung. Dieser getrennte Schritt lässt die veröffentlichten Suchfelder, vorberechneten Beziehungsranglisten und Vektoreingaben unverändert.

```bash
./mvnw -o -pl taxonomy-knowledge -am -Dtest=ArchitectureSearchTermsTest,ArchitectureHybridSearchTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```
