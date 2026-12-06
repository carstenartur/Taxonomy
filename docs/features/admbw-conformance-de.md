# ADMBw-Architekturabgabe vorbereiten

Taxonomy prüft einen ausdrücklich ausgewählten Git-Checkpoint und erzeugt
Modellierungsdaten mit den zugehörigen Befunden. Das eingebaute Profil
`admbw-2026.05-fffmlv-2.0-c1-s1-r7` umfasst ausgewählte Strukturregeln für
ADMBw 2026.05 und den FFFmLV-Leitfaden 2.0 vom 17. April 2026. Für die Abgabe
sind der im Vorhaben verlangte Stand und der zugehörige Leitfaden maßgeblich.
Die Bundeswehr veröffentlicht für PBN-Service- und Systemarchitekturen einen
eigenen Leitfaden. Die verlinkten Anlagen der Leitfäden
dienen der internen Projektbearbeitung. [Aktuelle Bundeswehr-Downloads](https://www.bundeswehr.de/de/organisation/ausruestung-baainbw/vergabe/methode-architektur)

## Regeln und Liefernachweise

| Thema | In Taxonomy geprüft oder vorbereitet | Für die Abgabe erforderlich |
|---|---|---|
| Architekturauftrag und Modellbeschreibung | Checkpoint, Repository, Zweig, Workspace, Projektkürzel und Prüfprofil sind im Bericht festgehalten. | Vorhabenspezifische Leitfadenfassung, geforderte Sichten, A1-Architekturbeschreibung mit Modell- und Projektmetadaten, Startpaket und Lieferformat mit dem Auftraggeber festlegen. |
| C1–S1, FFFmLV § 3.2.6.1 | Ordnerpfad `Service Specifications/C1-S1/Einordnung Fähigkeitslage`, Diagrammname, `Capability`, `ServiceSpecification` und `Exhibits` vom Dienst zur Fähigkeit. Einbezogen werden akzeptierte `REALIZES`-Beziehungen von Fähigkeit zu Core Service und akzeptierte `FULFILLS`-Beziehungen von Core/COI Service zu Fähigkeit. Bei ausgewählter gespeicherter Sicht gelten deren Element- und aufgezeichnete Beziehungsauswahl. | GUID und Katalogfassung im tatsächlichen Standardelementekatalog prüfen und das vorhandene Element wiederverwenden. Fehlende Fähigkeit als `Issue` erfassen und klären. Falls erforderlich, `Environment` und `EnvironmentalCondition` modellieren. |
| R7, FFFmLV § 3.2.8.3 | Ordnerpfad `Requirements/R7/Requirement Derivation`. Genau ein R7-Planungseintrag pro gespeicherter Anforderungsversion. `DerivedFrom` zeigt von der funktionalen oder nichtfunktionalen Anforderung zu genau einem `OperationalConstraint`. Ein optionales `ToBeRealizedBy` zeigt zu einer `CapabilityConfiguration` oder `ResourceRole`. Für R7-MK08 wird ein Katalogsubjekt als `OperationalArchitecture` oder `OperationalRole` über `Satisfy` mit der Vorgabe verbunden. | Das `Subjekt` der Anforderung muss mit dem vorgesehenen Systemelement übereinstimmen. Satzschablone und Tagged Values nach Require.7/SAMIT fachlich prüfen und im Zielmodell ergänzen. Das Katalogsubjekt und die Rollen des nativen `Satisfy`-Verbinders im Zielmodell prüfen. |
| Element- und Diagrammkonventionen | Name und Beschreibung für jedes in der Sicht ausgegebene Element. Die Beschreibung wird als Inhalt für EA-Notes angeboten. | Eindeutige Bezeichnungen und Glossar prüfen. Deutsch ist der Regelfall. Den tatsächlichen ADMBw-Diagrammtyp und Diagrammnotizen im Zielwerkzeug kontrollieren. |
| Weitere FFFmLV- und PBN-Sichten | Der Bericht enthält C1–S1 und R7. | Die im Vorhaben verlangten Sichten und Regeln separat ergänzen. Der ältere PBN-Service-/Systemleitfaden verwendet beispielsweise für R7 auch eine andere Ableitungsquelle. Die PFK-/Require.7-Übergabe hat einen eigenen Liefervertrag. |
| Austausch | Der JSON-Bericht enthält Typen, gerichtete Beziehungen und Befunde. Das optionale Sparx-Plugin schreibt beide Sichten als native ADMBw-Diagramme in eine QEA-Kopie. | Die Kopie im Zielwerkzeug mit der vereinbarten ADMBw-MDG öffnen. Diagrammtypen, Objekt- und Katalogidentitäten, Verbindungsrollen, Notes und Tags gegen die Vorgabe vergleichen. Das vereinbarte Lieferformat verwenden. |

Die Profilregeln stützen sich auf die Abschnitte 3.2.6.1 und 3.2.8.3 des
[FFFmLV-Leitfadens 2.0](https://www.bundeswehr.de/resource/blob/5932800/bc0578b2f8c9e9c132bb7dbf8dfc29ad/leitfaden-architekturen-fuer-die-fff-mit-loesungsvorschlag-pbn--data.pdf).
Die öffentlichen Metamodellbeschreibungen dokumentieren die Verbindungsrollen.
[ADMBw-Dokumentation 2026.05](https://www.bundeswehr.de/resource/blob/5570644/2df2e5da515c496b11d88588ed46443f/dokumentation-admbw--data.pdf)

Die Sparx-EA-Anleitung beschreibt ein natives QEAX-Projekt. Das konkrete Lieferformat
ergibt sich aus dem Vorhaben. [Sparx-EA-Anleitung der Bundeswehr](https://www.bundeswehr.de/resource/blob/5570650/237332d2cb398f280a68c45ebdeea384/dokumentation-verwendung-des-admbw-im-sparx-ea--data.pdf)

## Im Architektureditor

### Beziehungsrichtungen schon beim Modellieren vorgeben

Für eine verbindliche gesamte Lieferung **Strikte ADMBw-Lieferung für C1–S1 und R7 vorbereiten** wählen,
die Fundstelle im Architekturauftrag prüfen und die Zuordnung übernehmen. Die Regel gilt auch nach
einem erneuten Öffnen. Vorprüfung und nativer Download prüfen den gesamten ausgewählten
Checkpoint serverseitig. Auch ein direkter API-Aufruf oder eine engere Diagrammauswahl
kann die Vorgabe nicht aufheben. Die fachliche Abnahme und die im Auftrag verlangten
weiteren Sichten bleiben eigene Prüfpunkte.

Über **Verbindliche ADMBw-Regel für C1–S1 vorbereiten** lässt sich die
Fassung 2026.05 mit FFFmLV 2.0 § 3.2.6.1 als Quellenzuordnung vorbefüllen.
Die Zuordnung gilt nach Vorschau und Übernahme für diese Architektur. Eine
bereits eingetragene verbindliche Zuordnung lässt sich über denselben Knopf öffnen.

Im **Architekturauftrag** unter **Quellen und Modellierungsvorgaben** die Quelle mit
Ausgabe und Abschnitt eintragen. **Verbindlich**, **Gesamte Architektur** und die
Regel **Katalogbeziehungen auf ADMBw C1–S1 beschränken: Dienst und Fähigkeit
(2026.05 / FFFmLV 2.0)** auswählen und die Vorschau übernehmen. Der Eintrag
**ADMBw-Austauschkontext** allein beschreibt den Auftrag. Die verbindliche Regel
beschränkt die neuen Katalogbeziehungen auf Abbildungen, die sowohl der gewählte
Katalog als auch das unterstützte Lieferprofil kennen.

Für C1–S1 darf eine Fähigkeit über `REALIZES` auf einen Core Service verweisen.
Ein Core Service oder COI Service darf über `FULFILLS` auf eine Fähigkeit verweisen.
Beide Zuordnungen ergeben in der nativen Sicht `Exhibits` vom Dienst zur Fähigkeit.
Ein Vorschlag mit vertauschten Endpunkten wird weder übernommen noch automatisch
umgedreht. Andere Katalogbeziehungen ohne Abbildung in diesem Profil entfallen bei
dieser ausdrücklich beschränkten Erzeugung. R7-Verbinder entstehen aus der
versionierten Anforderungsplanung. Vorhandene Modelle und Checkpoints lassen sich
weiter einsehen. Das Aktivieren der Regel bereinigt sie nicht nachträglich.

### Abgabe am Checkpoint prüfen

1. Bei einer Fähigkeit unter **ADMBw-Elementzuordnung** die GUID des vorhandenen
   Katalogelements einschließlich geschweifter Klammern und die Katalogfassung
   erfassen. Bei den Diensten den Stereotyp `ServiceSpecification` und bei den
   für R7 benötigten Elementen deren ADMBw-Stereotyp auswählen. Für das Subjekt
   der operationellen Vorgabe die GUID und Fassung des Modellelementekatalogs
   erfassen.
2. Die Beziehungen von Fähigkeit und Dienst im Modell fachlich prüfen und
   akzeptieren. Unter **Planungsinformationen zur Anforderung** das Profil
   **ADMBw R7 Anforderungsherleitung** verwenden. Den Anforderungstyp, die
   Element-ID der operationellen Vorgabe, das zugehörige Katalogsubjekt und
   gegebenenfalls die Element-ID des vorgesehenen Systemelements angeben. Taxonomy hält die genaue Textversion und
   ihren SHA-256 fest. Bei einer neuen Textversion den R7-Eintrag erneut prüfen
   und speichern. Im selben Planungsdialog kann der Architekt Anforderungsart,
   Kritikalität, operative Bewertung, Priorität Vergabe und QS-Status eintragen.
   Der Prüfbericht und die native QEA übernehmen die gespeicherten Werte. Leere
   Felder bleiben in der QEA unbewertet. Importierte R7-Zuordnungen brauchen diese lokale Prüfung auch
   bei gleichem Text und gleicher Versionsnummer.
3. Einen Checkpoint erstellen und ihn in der Versionshistorie öffnen. Unter
   **ADMBw-Abgabe am Checkpoint prüfen** das Projektkürzel eintragen und bei Bedarf
   die Ausgangssicht für C1–S1 wählen. **Checkpoint prüfen** zeigt die Befunde
   direkt an. Der JSON-Download enthält zusätzlich die Modellierungsdaten. Die Sichten zeigen getrennt `CHANGES_REQUIRED` mit Befunden oder
   `REVIEW_REQUIRED` mit den offenen fachlichen und technischen Prüfungen.
4. Wenn die Strukturprüfung für beide Sichten durchgelaufen ist, für
   **ADMBw-QEA-Kopie herunterladen** eine geschlossene `.qea` bis 32 MiB und die
   GUID des gewünschten Modellwurzelpakets angeben. Die Basis muss die
   vereinbarten Kataloge enthalten. Für eine `ResourceRole` als Systemelement
   in Taxonomy die GUID und Fassung des vorhandenen EA-Parts hinterlegen.
   Der Export benötigt das [Sparx-Plugin](sparx-integration-de.md) mit Host-SPI 1.5.
5. Die erzeugte Kopie in Enterprise Architect mit ADMBw 2026.05 öffnen,
   die im Prüfbericht genannten Kontrollen durchführen und die offenen
   vorhabenspezifischen Anforderungen ergänzen.

Mit **Alle Quellobjekte des Checkpoints in der QEA-Lieferung verlangen** prüfen
Vorprüfung und Download zusätzlich, ob sämtliche Elemente, Beziehungen,
Anforderungen und Zuordnungen des Checkpoints in den zwei Liefersichten
vertreten sind. Die Bewertung zeigt ausgelassene Objekte und Gründe auch dann,
wenn die vollständige Lieferung gesperrt ist. Diese Wahl gilt für den jeweiligen
Export. Verlangt der gespeicherte Architekturauftrag bereits eine vollständige Lieferung, gilt die Prüfung automatisch. Der [Beispielfall Bibliotheksauskunft](../testing/administrative-architecture/bibliotheksauskunft-admbw.md) enthält die erzeugte QEA und das unabhängige SQLite-Prüfprotokoll für beide Sichten. Die fachlichen Prüfpunkte im Bericht gelten auch bei vollständiger Objektabdeckung.

Der Export erstellt die Paketpfade unter der ausgewählten Modellwurzel.
Eindeutige vorhandene Pakete werden wiederverwendet. Ein bereits vorhandenes
Diagramm mit demselben Namen im Zielpaket führt zum Abbruch. Die QEA-Basis und
ihre Katalogelemente werden unverändert übernommen. Der Export prüft für jede
Katalogreferenz die GUID, den nativen Elementtyp und den qualifizierten
ADMBw-Stereotyp in der Basis. Die Prüfung der tatsächlichen Katalogfassung
gehört zur fachlichen Abnahme. Die Diagrammnotizen halten den Git-Commit fest.
Die Anforderungsobjekte enthalten die ursprüngliche Modellreferenz, Textversion
und SHA-256 als Taxonomy-Tags.

Die nativen Typen und Verbindungen wurden mit der öffentlichen
[MASC-Musterarchitektur](https://github.com/Mitchel85/EAM-Toolfamilie/blob/6b1baa03bb097d3aa9afc8bde4d56e275e8a0e93/packages/core/fixtures/Musterarchitektur_MASC.qea)
und der [MDG 2026.05](https://github.com/Mitchel85/EAM-Toolfamilie/blob/6b1baa03bb097d3aa9afc8bde4d56e275e8a0e93/packages/rules/NAFv4-ADMBw-MDG-2026.05.xml)
abgeglichen. Die SQLite-Prüfung deckt Modellstruktur und Kopiererhalt ab.
Das Öffnen und Prüfen in der vereinbarten EA-Version, die Require.7-Pflichtfelder
und die projektbezogene Abnahme stehen separat an. Für den quellengebundenen
Entwurfsnachweis lässt sich der Entscheidungsbericht derselben Anforderungsversion
als JSON, CSV oder XLSX beilegen. Er ordnet Pflichten, ausgewählten Ablauf,
weitere geprüfte Einzelübergaben und offene Entscheidungen dem Quellstand zu.
Die Require.7-Pflichtfelder werden im Liefermodell geprüft.

## Vergleich am Ausbildungsportal

Der Stand R6 des fiktiven Ausbildungsportals wurde mit nativen Modellmustern
der öffentlichen MASC-QEA abgeglichen. Die beiden Modelle bearbeiten
unterschiedliche Aufgaben. Die MASC-Diagramme zeigen, welche nativen Typen und
Verbindungen Taxonomy in der jeweiligen Liefersicht abbilden kann.

| Gegenstand | MASC-Referenz und Ergebnis in R6 |
|---|---|
| C1–S1 | MASC enthält `Exhibits` vom Dienst zur Fähigkeit und in ausgewählten Sichten zusätzliche Umweltbedingungen oder Fähigkeitsabhängigkeiten. R6 enthält eine geprüfte `Exhibits`-Verbindung für die ausgewählte Dienst-Fähigkeits-Zuordnung. |
| R7 | MASC enthält `DerivedFrom`, `Satisfy` und in ausgewählten Sichten Verbindungen zu geplanten Realisierern. R6 enthält `DerivedFrom` und `Satisfy`. Ein geplanter Realisierer bleibt offen. Der native Anforderungstext ist vorhanden, fünf fachliche Bewertungsfelder sind zur Prüfung leer. |
| Abdeckung | Der R6-Checkpoint `c6ac3ebd843e1d9f10d88c9c356ccd2d0dace702` enthält 40 Elemente, drei Beziehungen und 21 Anforderungszuordnungen. Die gewählte Liefersicht umfasst vier Elemente, eine Beziehung und das Anforderungsdokument. Die 21 Analysezuordnungen bleiben im Gesamtmodell. Für 8 von 12 Anforderungsklauseln liegen konkrete Elementbeiträge mit wörtlichen Belegen vor. |
| Prüfergebnis | Das R6-Gesamtmodell hat 28 C1–S1-Befunde. Die ausgewählte Liefersicht und R7 stehen auf `REVIEW_REQUIRED`. Die QEA-Kopie bestand 454 Strukturprüfungen. Die fachliche Abnahme und die Sichtprüfung in Enterprise Architect stehen aus. |

Für CR-1038 *Information Management Services* belegt ein gleichnamiges Objekt
in MASC mit dem Quelltag `NATO C3 Taxonomy` den Typ `ServiceSpecification`.
Ein separat geprüfter Entwurf mit dieser Typisierung senkt die Zahl der
C1–S1-Befunde von 28 auf 27. Die native Objekt-GUID und die C3-UUID bezeichnen
unterschiedliche Identitäten. Die Fähigkeitszuordnung für diesen Dienst bleibt
offen. Die Liefermaske zeigt den Typbeleg bei eindeutigem Treffer an.

Die Analyse- und Lupenprüfung verwendete gespeicherte Testläufe und einen
kontrollierten OpenAI-kompatiblen Testdienst. Eine Qualitätsmessung mit einem
eigenständig antwortenden vLLM-Modell steht aus.

## Bildfolge zum Ausbildungsportal

Die Aufnahmen dokumentieren gespeicherte Teststände des fiktiven Ausbildungsportals.
Die [Anleitung zum Ablauf](../de/ARCHITECTURE_EDITOR.md#architecture-delivery-guide) führt durch die gezeigten Schritte.

![Offene Analysefrage zur Leseberechtigung für Auditprotokolle](../images/admbw-quickstart-01-offene-analysefrage.png)

![Architektur-Lupe untersucht den gewählten schreibgeschützten Snapshot](../images/admbw-quickstart-02-lupe-im-snapshot.png)

![Vorschau der Übernahme aus dem gewählten Snapshot in die Arbeitsarchitektur](../images/admbw-quickstart-03-uebernahmevorschau.png)

![Ausgefüllte Liefermaske mit nativer Referenz und wörtlichem R7-Beleg](../images/admbw-quickstart-04-native-referenz.png)

![Liefervorschau mit Prüfergebnissen für C1–S1 und R7 und der Abdeckung der gewählten Sicht](../images/admbw-quickstart-05-liefervorschau.png)

![Gerenderte C1–S1-Liefersicht des Ausbildungsportals mit gerichteter Beziehung](../images/admbw-quickstart-06-liefersicht.png)

## API

`GET /api/architecture/editor.admbw.json` erwartet `repositoryId`,
`workspaceScopeKey`, `branch`, den exakten `commit` und `projectCode`. Optional
beschränkt `viewId` C1–S1 auf die gespeicherte Sicht. R7 prüft die im
Checkpoint enthaltenen Anforderungen. Die Route setzt die Exportberechtigung und
Zugriff auf den ausgewählten Git-Kontext voraus.

`POST /api/architecture/editor.admbw.qea` verwendet dieselben Parameter und
zusätzlich `rootPackageGuid`. Der Request-Body enthält die geschlossene QEA-Datei
als `application/vnd.sparx.qea` oder `application/octet-stream`. Der Server
wiederholt die Strukturprüfung für den angegebenen Commit. Die Antwort enthält
die QEA-Kopie als Download und den Quellcommit im Header `X-Taxonomy-Commit`.
Die Berechtigung `integration:export` und der Zugriff auf den Git-Kontext
gelten auch für diesen Download.

Für eine Vorprüfung vor dem Download steht `POST /api/architecture/editor.admbw.qea/preflight` bereit. Sie verwendet dieselbe QEA-Basis, Modellwurzel und Checkpoint-Auswahl und liefert das Prüfergebnis als JSON. Mit `requireCompleteCoverage=true` lässt sich die vollständige Objektabdeckung auch für eine einzelne Lieferung verlangen. Eine bereits im Auftrag verbindlich gesetzte Vorgabe gilt bei beiden Aufrufen.

Die genaue Quellrevision, SHA-256-Fingerprints und die unterstützten QEA-Operationen
sind im [Austauschvertrag](qea-exchange-operation-evidence.md) dokumentiert.
