# Catalogue evidence / Katalogbelege

```sh
node --test tools/catalogue-evidence/inventory.test.mjs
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
