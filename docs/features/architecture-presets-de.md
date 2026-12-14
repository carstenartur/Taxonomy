# Organisationsvorlagen für Taxonomy

Eine Fachstelle hält ihre Architekturbausteine und Konventionen in einer
[gemeinsamen Vorlage](../../presets/municipal/architecture-preset.yaml).
Das [Standesamt](../../presets/examples/registry-office/architecture-project.yaml)
und die [Zulassungsstelle](../../presets/examples/transport/architecture-project.yaml)
verwenden denselben Archivdienst. Sie benennen die Akten unterschiedlich.
Die Zulassungsstelle ändert außerdem die Prüffrage zur Aufbewahrung.

## Ausprobieren

Das Beispiel verwendet Java 25 und den Taxonomy-Checkout als lokales Git-Repository.
Die Datei unter `presets/<presetId>/architecture-preset.yaml` muss im ausgewählten
Commit liegen. Alternativ kann ein separates lokales Repository die Vorlagen enthalten.
Beide benötigten Commits und ihre Dateien müssen lokal verfügbar sein.

```bash
./mvnw -pl taxonomy-app -am package -DskipTests
taxonomy_preset() {
  java -Dloader.main=com.taxonomy.workspace.preset.ArchitecturePresetCli \
    -Dloader.path=taxonomy-app/target/features -jar taxonomy-app/target/taxonomy-app-*.jar "$@"
}
registry="$PWD"
commit="$(git rev-parse HEAD)"
project=presets/examples/registry-office
taxonomy_preset preview "$registry" "$commit" "$project"
```

In der JSON-Vorschau enthält `settings` die alten und neuen Standardwerte
sowie die wirksamen Werte nach lokalen Anpassungen. `model` zeigt die
geänderten Modellblöcke mit Ausgangs- und Zieltext. Bei widersprüchlichen
Änderungen enthält `conflicts` die betroffenen Felder und Werte. Es gibt
dann keinen gültigen `token`. Nach fachlicher Prüfung den angezeigten
Token einsetzen und ein neues Ausgabeverzeichnis wählen.

```bash
taxonomy_preset apply "$registry" "$commit" "$project" '<token>' standesamt
taxonomy_preset preview "$registry" "$commit" presets/examples/transport
```

Für die Zulassungsstelle den zweiten Token und ein eigenes Ziel verwenden.
Der Token bindet die Eingaben und Ergebnisse an die Vorschau. Er ersetzt
keine Berechtigungsprüfung. Ein veralteter Token oder ein bestehendes Ziel
stoppt die Übernahme. Die CLI schreibt weder ins Vorlagen-Repository noch
in das Eingabeprojekt und kontaktiert keinen Anbieter.

## Ergebnisse verwenden

| Datei | Wirkung |
|---|---|
| `architecture-project.yaml` | Lokale Eingabe mit Anforderung und expliziten Abweichungen für das nächste Update. |
| `architecture-preset.lock.json` | Projekt, Vorlage, Version, genauer Git-Commit, SHA-256 des YAML-Inhalts, lokale Abweichungen und Prüfsumme der erzeugten Ausgangsversion. Mit dem Modell versionieren. |
| `architecture.taxdsl` | Validierter Entwurf mit Architekturauftrag, Versionsnachweis, Elementen, eingefrorenen Bausteinen und begründeten Beziehungsvorschlägen im Status `proposed`. Im [DSL-Editor](../de/USER_GUIDE.md#dsl-editor-panel) in einer beschreibbaren Arbeitskopie prüfen und explizit committen. |
| `analysis.json` | Anfragerumpf für `POST /api/analyze`. Nach Auswahl des passenden Arbeitsbereichs authentifiziert senden. Enthält den unveränderten Anforderungstext, Sprache, Anbieter und Analyseumfang. Der Server prüft die verfügbaren Architekturfragmente im aktuellen Modell. |

Die Vorlage nutzt `CUSTOM_OPENAI` für einen serverseitig eingerichteten
OpenAI-kompatiblen Anbieter, etwa vLLM. Die Modellvorgabe
`modelId: kommunal/architektur` mit `modelRevision: pilot-1` ist ein
fiktives Beispiel. Sie dient der fachlichen Prüfung. Änderungen erscheinen
im Vergleich und im Architekturauftrag unter `referenceArchitecture`.
Die Anfrage enthält nur die Anbieterkennung. Der Server bestimmt das
tatsächlich freigegebene Modell, den Endpunkt und die Zugangsdaten.
Der im Auftrag angegebene Modellstand ist kein Nachweis der Ausführung.

Der Auftrag enthält das Lexikon und die `promptRules` als
Entscheidungshinweise in `decision` und die `reviewRules` als Prüfpunkte
in `deliverables`. Die Analyse erfasst die Felder mit dem ausgewählten
Modellstand. Die CLI ändert keine Systemprompts und genehmigt keine Beziehungen.

## Aktualisieren und Konflikte prüfen

1. Bei bestehender Architektur den aktuellen Projektstand als
   `architecture.taxdsl` neben die Projektdatei legen. Beim Update die
   vorhandene Lockdatei behalten. Zusätzliche Projektdateien bleiben
   im Eingabeprojekt und werden nicht kopiert.
2. Für geänderte Organisationsvorgaben die Vorlagenversion erhöhen und die
   Änderungen in Git prüfen. Dann `taxonomy_preset preview "$registry" "$neuer_commit" standesamt`
   mit der vollständigen Commit-ID ausführen.
3. Die CLI erzeugt die alte Basis aus Git und den gespeicherten Abweichungen
   erneut. Der semantische Dreiwegevergleich verbindet diese Basis, das lokale
   Modell und das neue Ziel. Unabhängige lokale Änderungen bleiben erhalten.
   Eine lokale Vorgabe wie `/lexicon/records` hat Vorrang. Ein geänderter
   Standard bleibt in der Vorschau mit `overridden: true` sichtbar.
4. Bei gleichzeitiger Änderung desselben Modellfelds lokal entscheiden.
   Den gewünschten Text bei Bedarf als Abweichung eintragen und die Vorschau
   wiederholen. Entfallene oder unzulässige Pfade müssen korrigiert werden.
   Die übernommenen Dateien lassen sich auf einem Projektbranch prüfen.
   Ältere Bausteinversionen sind über den vorherigen Git-Stand verfügbar.

## Format und Grenzen

Alle Felder des Beispiels sind Pflichtfelder. Leere Zuordnungen mit `{}`
angeben, numerische Versionen als Text in Anführungszeichen schreiben.
Die CLI akzeptiert bis zu 256 KiB pro YAML-Datei, 1 bis 16 Bausteine,
insgesamt 128 Elemente und 256 Beziehungen. Jedes Feld im erzeugten
Architekturauftrag darf höchstens 4096 Zeichen enthalten. Der Standardkatalog liefert die
gültigen Taxonomiewurzeln. Element-IDs sind vorlagenweit eindeutig und
Beziehungen verbinden Mitglieder desselben Bausteins.

Begriffe wie `{{records}}` werden einmalig in Texten aufgelöst.
Lokale Abweichungen dürfen vorhandene Textfelder unter `lexicon`,
`promptRules`, `reviewRules`, das Feld `objective`, `analysis/provider`,
`analysis/language`, Titel und Beschreibungen von Bausteinen und Elementen
sowie Beziehungsbegründungen ersetzen. Beispiel für einen Pfad ist
`/blocks/archive/relations/storage/rationale`. IDs, Typen und Beziehungsziele
bleiben durch die projektübergreifende Vorlage festgelegt.
