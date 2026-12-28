# Catalogue evidence / Katalogbelege

```sh
node --test tools/catalogue-evidence/inventory.test.mjs tools/catalogue-evidence/review.test.mjs
node tools/catalogue-evidence/check.mjs
```

The check reads the shipped JSON without a database or model. Edges are
unique by source UUID, type and target UUID. Paired evidence requires a field
and excerpt for both codes. External coverage counts a listed publication ID
and nonempty locator. The tool does not verify publication contents, language
quality, human approval, installed overrides or retrieval accuracy.

Die Auswertung prüft den Aufbau der ausgelieferten Daten. Eine externe
Fundstelle belegt hier nur die Verknüpfung im Katalog. Sie ersetzt weder
eine fachliche Prüfung noch die Messung der tatsächlichen Wiederverwendung.
Eine Zahl unterschiedlicher Endpunkte ist keine Zahl freigegebener Bausteine.

## Treffer am Modell prüfen / Review search hits against a model

```sh
node tools/catalogue-evidence/check.mjs tools/catalogue-evidence/chat-selection.json
node tools/catalogue-evidence/check.mjs --coverage
```

Die Beispieldatei simuliert einen Suchtreffer zum Notfallchat und eine
vorhandene Komponente. Für eigene Fälle die Treffer in Suchreihenfolge als
`rankedUuids` (1 bis 50) und die im Modell bekannten Katalog-UUIDs als
`modelUuids` eintragen. Beide Listen beziehen sich auf denselben Katalog.
`language` wählt `de` oder `en`. Katalog-ID und Definitionsfingerabdruck
müssen passen. Sie bestätigen keine unveränderte Paketdatei.

1. UA-1277 nutzt den bereits gelisteten Dienst CR-1060. Die Textbelege
   und die Bedingung für zeitnahe Kurznachrichten prüfen.
2. CR-1060 kann auf DNS (CR-1080) angewiesen sein. Der vollständige Pfad
   zeigt, warum DNS als indirekter Kandidat erscheint. Direkt konfigurierte
   Adressen können diese Voraussetzung entfallen lassen.
3. Am konkreten Modell prüfen, ob der Beleg zutrifft. Eine fehlende UUID
   in der Eingabe beweist keine Versorgungslücke. Kein Schritt verändert
   das Modell oder trifft eine fachliche Entscheidung.

The chat example uses a synthetic hit list and model selection with the
shipped catalogue. Replace the arrays with ranked search UUIDs and the
catalogue UUIDs present in the selected model. Order is preserved. Unknown
hits have a null code and no inferred paths. The report explains outgoing
USES, DEPENDS_ON and REQUIRES hypotheses, plus USES followed by DEPENDS_ON.
It retains each step's conditions, rationale and source quotes. The latter
remain in their source language. Directly configured messaging endpoints
may not require DNS. Presence in the supplied model list does not prove fit.

The coverage command enumerates all endpoints. For the 535 hypotheses
in the checked edition, 118 of 433 endpoints start at least one supported
path. There are 170 direct paths and 33 two-step paths. These counts measure
catalogue structure. The tool does not run hybrid search, estimate a hit
rate, or accept a relation. Use the [intake benchmark](../../docs/dev/INTAKE_BENCHMARK.md)
for independent retrieval measurements.

## Maven / JUnit

The JUnit entry point runs both suites and the coverage command.
Der reguläre Maven-Testlauf erfasst diese Prüfungen über `JavascriptContractTest`.

```sh
./mvnw -B -pl taxonomy-tooling -am test -Dsurefire.failIfNoSpecifiedTests=false \
  -Dtest=JavascriptSourceOwnershipTest,JavascriptContractTest \
  -Dtaxonomy.javascript.sources=.github/scripts/catalogue-evidence.test.mjs
```
