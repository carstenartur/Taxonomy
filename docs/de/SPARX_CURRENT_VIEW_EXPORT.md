# Die angezeigte Architektur für Sparx EA exportieren

Unter **Architektur → Export** erstellt **Sparx EA / XMI (Kopie, experimentell)** aus der angezeigten Arbeitsansicht ein ZIP. Der Export benötigt keinen weiteren KI-Aufruf. Die Datei ist für den Import in eine separate EA-Testkopie vorgesehen.

| Datei | Was Sie prüfen können |
|---|---|
| `architecture.xmi` | Elemente und gerichtete Beziehungen im Profil `sparx-xmi-2.1@3`. Stereotyp und Tags kennzeichnen den ursprünglichen Taxonomy-Typ, auch bei Abbildung als UML-Assoziation. Gespeicherte Beziehungsbelege erscheinen in Tags und Verbindernotizen. |
| `manifest.json` | Quell-IDs, neue GUIDs dieser Lieferung, Quell- und Zielendpunkte, Zuordnungen, Verluste und SHA-256 der XMI-Datei. |
| `README.txt` | Importanleitung für die Testkopie. |

Öffnen Sie vor dem Import das Manifest und prüfen Sie Typen, Richtungen und Verluste. Lassen Sie den Diagrammimport in EA deaktiviert. Das XMI enthält die Modellobjekte und Verbindungen. Für native Diagrammplatzierungen steht der QEA-Dateiaustausch zur Verfügung. Jeder Direktexport erhält eigene GUIDs. Die Arbeitsansicht und der Synchronisationsstand bleiben erhalten.

Für die wiederholte Übergabe mit stabilen Zuordnungen wählen Sie im Architektureditor **Werkzeugintegrationen**. Dort können Sie XMI-Änderungen vor der Übernahme prüfen. Mit installiertem Sparx-Plugin lässt sich auch eine `.qea`-Kopie auf Basis der zuvor importierten Datei erzeugen. Eine ADMBw-Lieferung für C1–S1/R7 hat im Editor eine eigene Checkpoint-Prüfung. Die Produktabnahme der Kopien in einer lizenzierten EA-Installation steht aus. [Werkzeugintegrationen](../features/sparx-integration-de.md) · [ADMBw-Lieferung](../features/admbw-conformance-de.md)
