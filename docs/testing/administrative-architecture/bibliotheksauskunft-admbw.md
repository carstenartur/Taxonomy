# Bibliotheksauskunft im strikten ADMBw-Profil

Der Auskunftsdienst soll die freigegebenen Öffnungszeiten einer fiktiven Stadtbibliothek anzeigen. Der gespeicherte Architekturauftrag verlangt die vollständige Abbildung seines Checkpoints im unterstützten Profil für C1–S1 und R7. Die Prüfung verwendet eine lokal gestartete Taxonomy-Installation, eine neue private Arbeitskopie, den separat installierten Sparx-Export und eine eigens erzeugte SQLite-Basis. [DSL-Quelle](../municipal-acceptance/inputs/ADMBW-BIB-001.dsl) · [Erzeugte QEA-Datei](bibliotheksauskunft.qea) · [Prüfprotokoll mit SHA-256 und Git-Checkpoint](bibliotheksauskunft-pruefung.json)

Die Strukturprüfung erfasste **5 von 5 Architekturelementen, 1 von 1 Quellbeziehungen und 1 von 1 Anforderungen**. Sie meldete keine Auslassungen. Der Preflight lieferte für denselben Git-Checkpoint `ALL_SOURCE_OBJECTS_REPRESENTED`. Sowohl Preflight als auch Download wurden mit dem Anfrageparameter `requireCompleteCoverage=false` aufgerufen. Der in der Architektur gespeicherte Auftrag aktiviert die Vollständigkeitsprüfung eigenständig.

| Sicht | Vom Client ausgehender nativer Konnektor | Ziel |
|---|---|---|
| C1–S1 | ServiceSpecification · Exhibits | Capability |
| R7 | FunctionalRequirement · DerivedFrom | OperationalConstraint |
| R7 | OperationalRole · Satisfy | OperationalConstraint |
| R7 | FunctionalRequirement · ToBeRealizedBy | CapabilityConfiguration |

Ein unabhängiger SQLite-Reader prüfte die heruntergeladene Kopie auf Datenbankintegrität, zwei MDG-Diagrammtypen, sechs dargestellte Objekte und vier gerichtete Konnektoren. Er bestätigte bei allen zehn Objekten und Konnektoren den qualifizierten Stereotyp in `t_xref`. Die Fähigkeit und die Betriebsrolle verweisen auf dieselben GUIDs wie in der synthetischen Basis. Beide Diagrammnotizen nennen den geprüften Git-Checkpoint. Die native Anforderung enthält ihren Originaltext, Versionsnummer 1 und dessen SHA-256. Die Eingabebasis blieb byteidentisch.

Die gespeicherte Kopie ist 45.056 Byte groß und gehört zum Test-Checkpoint `4dd5f1d7e6dcafc6492b0569361c733770bbf017`. Ihr SHA-256 ist `ed939e291d520ab4efd69536a3ddb4ffd0ec5750a0b3b307d6fdd78da3aff960`. Der unabhängige Lesecheck lässt sich lokal mit Node.js 24 ausführen.

```sh
node .github/scripts/read-strict-admbw-copy.mjs docs/testing/administrative-architecture/bibliotheksauskunft.qea docs/testing/administrative-architecture/bibliotheksauskunft-pruefung.json
```

## Reproduzieren

Benötigt werden Node.js 24 mit Playwright und Chromium sowie eine **lokale, entbehrliche Taxonomy-Installation** mit aktiviertem Multi-Repository-API und einem Testkonto, das Arbeitskopien erstellen darf. Das separat gebaute Sparx-Plugin muss auf diesem Host installiert und gestartet sein. Der Pilot legt seine eigene Arbeitskopie an. Er schreibt seine Dateien in ein neues Unterverzeichnis des konfigurierten Ausgabeordners. [Sparx-Plugin bauen und installieren](../../../plugins/taxonomy-sparx-plugin/README.md)

```sh
TAXONOMY_QA_BASE_URL=http://127.0.0.1:18080 \
TAXONOMY_QA_USER=admin \
TAXONOMY_QA_OUTPUT=target/admbw-bibliothek \
node .github/scripts/strict-admbw-native-pilot.mjs
```

Das Testpasswort wird über `TAXONOMY_QA_PASSWORD` in der Umgebung bereitgestellt. Ein vorhandenes Chromium lässt sich über `CHROMIUM_EXECUTABLE` wählen. Der Pilot speichert die erzeugte Basis, die native Kopie und `proof.json` mit den tatsächlich gelesenen Befunden. Jede Wiederholung bekommt einen eigenen Git-Checkpoint. Dadurch ändern sich auch die abgeleiteten GUIDs neuer Objekte und der SHA-256 der QEA-Datei. Die fachliche Abnahme und das Öffnen in Sparx Enterprise Architect oder PCS sind separate Prüfschritte.
