# Architekturbausteine für eine Zielorganisation

## Auswahl im Architekturauftrag

Für eine Anforderung kann dieselbe fachliche Aufgabe in zwei Organisationen bereits unterschiedlich umgesetzt sein. Ein Kreis kann einen zentralen Vergabedienst betreiben, während ein Unternehmen seine Vergaben in einer Einkaufsanwendung bearbeitet. Die Auswahl beginnt bei der im Architekturauftrag genannten Zielorganisation. Anmeldekonto, Mandant, Herausgeber eines Referenzmodells und Zuständigkeit für einen C3-Knoten beantworten jeweils andere Fragen.

1. Die für den Entwurf relevanten Einheiten im Organisationsverzeichnis der Architektur anlegen. Die bevorzugten Anwendungen oder Dienste müssen als Elemente in derselben Architektur existieren.
2. Im Architektureditor im **Architekturauftrag** die **Zielorganisation** wählen. Bei einem neuen Auftrag auch das Pflichtfeld **Ziel** ausfüllen. Die Änderung in der Vorschau prüfen und übernehmen.
3. Unter **Bevorzugte lokale Bausteine** die regelgebende Einheit, den fachlichen Baustein und das vorhandene Modellelement auswählen. Einen Grund angeben und die Änderung über die reguläre Änderungsvorschau übernehmen. Pro Einheit und Baustein gibt es einen direkten Verweis. Die Auswahl **Geerbte oder allgemeine Umsetzung verwenden** entfernt ihn.
4. Bei der Anforderungsanalyse die Architekturbausteine aktivieren. Die Vorschau zeigt die anhand der Anforderung erkannten Bausteine. Für einen passenden bevorzugten Baustein nennt sie die vorgesehene lokale Umsetzung, die Zielorganisation und die Einheit, von der die Regel stammt.

Eine Organisation kann ihre Regel zusammen mit ihren Diensten in einer gemeinsamen Ausgangsarchitektur pflegen. Mehrere Analysen, die von diesem Stand ausgehen, verwenden dieselben Festlegungen. Wird ein neuer Architekturzweig aus diesem Stand erstellt, enthält er die dokumentierten Regeln und Elemente bereits. Spätere Änderungen am Ausgangsstand werden über die übliche Versionsübernahme wirksam. Wer mit einer leeren, unabhängigen Architektur beginnt, startet mit der allgemeinen Auswahl.

## Entscheidung für einen Baustein

| Frage | Entscheidung |
| --- | --- |
| Ist das konkrete Muster für die Anforderung fachlich belegt? | Das bestehende Verfahren prüft die Textstellen, die erforderlichen Rollen und die zugelassenen C3-Kandidaten. Eine Präferenz erhält erst bei einem vorgeschlagenen Muster Wirkung. |
| Darf das aktive Modellierungsprofil diesen Vorschlag verwenden? | Das Profil wird vor der Zuordnung angewandt. Im strikten ADMBw-Modus bleiben die allgemeinen Bausteinvorschläge einschließlich ihrer lokalen Umsetzung unterdrückt. |
| Hat die Zielorganisation für dieses Muster eine eigene Umsetzung? | Ihr direkter Verweis gewinnt. Andernfalls wird die Organisationshierarchie von der unmittelbaren übergeordneten Einheit aus bis zur Wurzel durchsucht. Für jedes Muster gewinnt der erste zutreffende Verweis. |
| Welche Alternativen bleiben sichtbar? | Fehlt entlang dieser Linie ein Verweis, bleibt der allgemeine, für die Anforderung zulässige Baustein verfügbar. Eine Regel aus einem Geschwisterzweig kommt für diese Auswahl nicht in Betracht. Unter geeigneten Vorschlägen werden solche mit lokaler Präferenz zuerst angeboten. |
| Was wird wiederverwendet? | Der Vorschlag verweist auf die Identität des vorhandenen Modellelements. Es entsteht weder eine zweite Kopie des Dienstes noch automatisch eine neue Modellbeziehung. Ob das Element eine geforderte Übergabe tatsächlich leistet, braucht weiterhin einen Projektnachweis. |

**Beispiel.** Für das Muster `PROCUREMENT_AWARD` hinterlegt der Kreis `kreis-vergabeportal`. Das Bauamt ist dem Kreis untergeordnet und hat keine eigene Regel. Bei einer passenden Vergabeanforderung erhält es deshalb den Vorschlag `kreis-vergabeportal`. Hinterlegt das Schulamt für dasselbe Muster `schulbeschaffung`, gilt dieser Verweis für das Schulamt und seine Untereinheiten. Er ändert den Vorschlag für das Bauamt nicht. Ohne Zielorganisation bleibt die Auswahl allgemein. Beide lokalen Namen sind fiktiv.

## Herkunft und Änderungen

Der Editor speichert die Zielorganisation im versionierten Architekturauftrag und die Präferenz bei der regelgebenden Einheit. Beide verwenden stabile Kennungen. Einheiten mit gleicher Bezeichnung in unterschiedlichen Arbeitsbereichen haben dadurch keinen gemeinsamen Geltungsbereich. Die Analyse liest Regeln und Modellelemente zusammen aus dem berechtigten Stand der ausgewählten Architektur. Es gibt keine arbeitsbereichsübergreifende Suche nach gleichnamigen Diensten.

Im Analysestand werden Familie und Ausgabe des Musters, Zielorganisation, Regelherkunft, Elementkennung, Typ, Bezeichnung, Repository und SHA-256 des gelesenen Architekturdokuments gespeichert. Der berechtigte Ausgangsstand mit Commit oder semantischer Revision ist über die Modellbindung nachvollziehbar. Bericht und Evidenztabelle können die damalige Auswahl wiedergeben, auch wenn eine Einheit umbenannt oder ihr bevorzugter Dienst später ausgetauscht wird. Für die Mustererkennung gilt weiterhin das konfigurierte Kandidatenbudget.

In der Architekturwerkbank zeigt die Knotendetailansicht die für den zugehörigen Baustein ausgewählte Umsetzung. In der ArchiMate-Austauschdatei und der Visio-Formdatentabelle steht dafür die Eigenschaft `taxonomy.preferredFragmentImplementations`. Sie identifiziert den Baustein und die Ausgabe, das lokale Element, beide Organisationseinheiten und den Modellstand. Diese Eigenschaft gehört zu den sichtbaren, an den Baustein gebundenen C3-Elementen. Dadurch kann ein anderes Werkzeug dieselbe Auswahl nachvollziehen. Eine zusätzliche fachliche Verbindung ist dafür nicht erforderlich.

FITKO, GEMMA und EIRA lassen sich als externe Referenzen zu derselben Anforderung heranziehen. Eine passende Beziehung der FITKO belegt beispielsweise einen Informationsfluss im veröffentlichten Referenzmodell. Ob der lokale Vergabedienst diese Übergabe tatsächlich übernimmt, entscheidet sich an der eigenen Architektur. [Öffentliche Referenzmodelle](VERWALTUNGSINTEGRATION.md)

Auch für Unternehmen gibt es öffentliche Referenzarchitekturen. IT4IT von The Open Group beschreibt das Management digitaler Produkte und Dienste über deren Lebenszyklus. BIAN gliedert Bankfunktionen in standardisierte Service Domains. Für die Entwurfsarbeit dienen beide hier als ergänzende Quellen. Die mitgelieferten Modellausschnitte stammen von FITKO und GEMMA. [IT4IT](https://help.opengroup.org/hc/en-us/articles/32119769776402-The-IT4IT-Certification-Program) · [BIAN Service Landscape](https://bian.org/deliverables/service-landscape/)

## Veröffentlichte Teilarchitekturen

Zusätzlich zum Verweis auf ein bevorzugtes Einzelelement kann die Analyse einen bereits veröffentlichten Teilgraphen des ausgewählten Modells vorschlagen. Das funktioniert in der Vorschau und bei der Kandidatenprüfung mit Beziehungen. Für die Suche sind eine Zielorganisation, die Freigabe zur Bausteinprüfung und eine ausdrückliche Regel für diese Veröffentlichung in derselben Architektur erforderlich. Die nächstgelegene Organisationsregel gilt. `EXCLUDE` schließt den Vorschlag aus. `REQUIRE` hat Vorrang vor `PREFER`. Die Erfüllung einer Vorgabe muss der Architekt prüfen.

Die Auswahl setzt mindestens zwei gemeinsame Suchwörter in einer positiv formulierten Textpassage voraus. Eines davon muss auch in einem Baustein- oder Elementtitel vorkommen. Für jeden Endpunkt muss eine eindeutige Katalog-UUID vorliegen. Sämtliche Knoten müssen zur aktuellen Kandidatenmenge und zum ausgewählten Modellierungsumfang gehören. Ein ausgeschlossener Beziehungstyp, eine abgelehnte Beziehung oder eine unzulässige Richtung verhindert die Übernahme des Vorschlags. Das gilt auch bei einem Teilumfang, in dem ein Endpunkt fehlt.

Eine Analyse berücksichtigt bis zu drei Vorschläge mit jeweils höchstens acht Elementen und zwölf Beziehungen. Größere Veröffentlichungen werden ausgelassen. Die Auswahl wird zusammen mit der Ausgaberichtung der Beziehungen, dem Versionsbezug, den Schnittstellen und der Belegstelle gespeichert. Der fachliche Entwurf erhält als Prüfhinweise nur die Regelart und die Katalogkennungen und Beziehungen der passenden Teilgraphen. Lokale Titel und Organisationskennungen bleiben aus diesen Hinweisen heraus. Die Installation eines Bausteins bleibt eine gesonderte Entscheidung im Editor. Andere Repositories werden dabei nicht durchsucht.

## Ausgangspunkt für einen Notfallarbeitsplatz

Ein geprüftes ArchiMate-Istmodell der Organisation ist eine gute Grundlage für die Bestandsaufnahme. Für das technische Mapping in Taxonomy bleibt C3 geeignet. Der [ArchiMate-Import](../dev/ARCHIMATE_IMPORT_SAFETY.md) ordnet Elemente zu und kann zulässige Beziehungen übernehmen. Er erzeugt keine vollständig editierbare Kopie aller Sichten und keine Freigaben als lokale Bausteine. Zuerst die Importvorschau und die nicht zugeordneten Endpunkte prüfen. Anschließend die benötigten Teilgraphen im gewählten Modell mit eindeutigen Katalogverweisen veröffentlichen und für die Zielorganisation festlegen.

Im Eingabebereich **Wiederverwendbare C3-Teilarchitekturen prüfen** wählen. Für die funktionale Sicht kommen insbesondere Nutzeranwendungen (UA) und Kerndienste (CR) infrage. Für die Ablauf- und Plansicht zusätzlich Geschäftsprozesse (BP) und Informationsprodukte (IP) wählen. Die strikte ADMBw-Vorgabe unterdrückt diese Bausteinvorschläge.

| Muster | Prüfauftrag | Editierbares Referenzmodell |
|---|---|---|
| Zugang bei Ausfall | Welche unabhängigen Zugangswege und Berechtigungsprüfungen stehen zur Verfügung? | [CONTINUITY_ACCESS.xml](../../taxonomy-app/src/main/resources/static/architecture-fragments/c3-fragments-v5/CONTINUITY_ACCESS.xml) |
| Geschützte Zusammenarbeit | Welche Nachrichten und gemeinsamen Dokumente dürfen die Beteiligten austauschen und ändern? | [PROTECTED_COLLABORATION.xml](../../taxonomy-app/src/main/resources/static/architecture-fragments/c3-fragments-v5/PROTECTED_COLLABORATION.xml) |
| Aktivierung und Rückkehr | Wer entscheidet über die Aktivierung und wann ist die Rückkehr freigegeben? | [SERVICE_RECOVERY.xml](../../taxonomy-app/src/main/resources/static/architecture-fragments/c3-fragments-v5/SERVICE_RECOVERY.xml) |

Die Vorschau erstellt für explizit angeforderte Aktionen einen unbestätigten Ablauf aus Bausteinen. Die Beziehungen im Katalog allein begründen keine fachliche Übergabe. Die Detailanalyse kann bei einem eindeutigen Gegenstand und Zustand in derselben Passage fehlende Übergaben zwischen Modellschritten vorschlagen. Die Oberfläche und die Empfängerdokumente unterscheiden Sprachmodell, wiederverwendetes Muster, bereits ermittelte Anforderung und Zustandsabgleich. Historische Schritte ohne Herkunft bleiben dabei unverändert. Eine Passage bleibt fachlich offen, solange lediglich ein Baustein erkannt wurde.

Die [hybride Suche](../testing/local-onnx-multilingual-retrieval.md) kann mit einem vor Ort bereitgestellten Modell laufen. Dafür `TAXONOMY_EMBEDDING_ENABLED=true` und `TAXONOMY_EMBEDDING_MODEL_DIR` setzen. `TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD=false` vermeidet Laufzeitdownloads. Bis die Vektoren bereit sind, bleibt die Vorschau lexikalisch. Die Anzeige des Suchverfahrens prüfen. Der [Redaktionsablauf](../dev/CATALOGUE_SEARCH_CONTEXT.md) erklärt, wie neue Suchwörter und Gegenbeispiele vor der Auslieferung geprüft werden.

Bei einem realen Einsatz müssen die Abhängigkeiten des lokalen Betriebs mit den eingelesenen Daten abgeglichen werden. Die [openDesk-Betriebsdokumentation](https://docs.opendesk.eu/operations/architecture/) beschreibt die Rolle der Identitätsdienste. Der [BSI-Standard 200-4](https://www.bsi.bund.de/SharedDocs/Downloads/DE/BSI/Grundschutz/BSI_Standards/standard_200_4.pdf?__blob=publicationFile&v=8) hilft bei der fachlichen Prüfung von Notbetrieb und Wiederherstellung. Ein vorgeschlagenes Muster belegt weder die Unabhängigkeit von der primären IT noch erfolgreiche Wiederanlauftests.

## Technische Vorschläge prüfen

Für eine neue Kandidatenanalyse **Architekturbausteine** einschalten, die benötigten Katalogbereiche auswählen und die Analyse mit Beziehungen starten. Ab Katalogausgabe `c3-fragments-v6` kann die Architektursicht auch bei einer unvollständigen KI-Analyse technische Vorschläge enthalten. Die verlinkten ArchiMate-Referenzmodelle aus v5 bleiben gültig.

1. Im gespeicherten Ergebnis die Rolle und die markierte Originalstelle prüfen. Ein Baustein bezeichnet eine mögliche Umsetzung. Eine Anforderung an Kurznachrichten legt beispielsweise noch kein konkretes Produkt fest.
2. Bei einer vorgeschlagenen Abhängigkeit beide Endpunkte und die Voraussetzung prüfen. Für eine Verbindung müssen beide freigegebenen Katalogeinträge im selben vorgeschlagenen Baustein vorkommen und eine passende redaktionell vorbereitete Beziehung besitzen. Der Vorschlag bleibt unbewertet. Fachliche Übergaben und bestätigte Beziehungen werden separat geführt.
3. Für den Zugang bei Ausfall können ausdrücklich geforderte Datenhaltung, Namensauflösung und Zeitsynchronisation hinzukommen. Prüfen, ob diese Dienste im Ausfallfall unabhängig verfügbar sind. Die Nennung eines Dienstes allein erzeugt keine Verbindung.
4. Nur fachlich geprüfte Änderungen übernehmen. Die Analyse ändert das Modell nicht automatisch. Beim nächsten Git-Prüfpunkt dokumentiert das Portfolio bestätigte und abgelehnte Elementzuordnungen mit Entscheidungsstatus. Ungeprüfte Vorschläge bleiben im Analyseergebnis. Die Übernahme eines gesamten Ergebnisses in den Editor ist eine eigene Aktion und enthält auch offene Vorschläge.

Ein ausgeschalteter Bausteinmodus, eine reine Taxonomiebewertung und ältere Aufnahmen erhalten keine nachträglichen Vorschläge.

## Prüfung im Projekt

Ein angemeldeter Architekt hat im Chromium-Browser an einem laufenden Taxonomy-Server mit vollständigem C3-Katalog dieselbe Vergabeanforderung geprüft. Der Editor speicherte die Festlegungen in einer privaten Arbeitskopie. Die reguläre Analysevorschau ergab folgende Auswahl.

| Architekturstand | Zielorganisation | Gewählte Umsetzung | Festgelegt durch |
| --- | --- | --- | --- |
| Revision 3 | Vergabestelle | Vergabeportal | Stadt |
| Revision 4 | Bauamt | Bauvergabeportal | Bauamt |
| Revision 5 | Landesbetrieb | Allgemeiner Vergabebaustein | – |
| Revision 6 | Ohne Zielorganisation | Allgemeiner Vergabebaustein | – |
| Erneuter Aufruf der Revision 3 nach Revision 6 | Vergabestelle | Vergabeportal | Stadt |

Beim erneuten Aufruf lieferte die Vorschau dieselbe Elementkennung und dieselbe SHA-256-Prüfsumme des Architekturmodells wie beim ersten Aufruf. Die Hinweise im Browser nennen sowohl die Zielorganisation als auch die Einheit, auf deren Regel die Auswahl beruht. [Anforderung, Regeln und Prüfergebnisse](../testing/fragment-reuse/organization-example.json) · [Festlegung im Editor](../testing/fragment-reuse/organization-editor-de.png)

![Vorschlag für die Vergabestelle beim erneuten Aufruf von Revision 3](../testing/fragment-reuse/organization-preview-de.png)

Mit Java 25 lässt sich die Auswahllogik mitsamt Autorisierung, Snapshot und Export über Maven prüfen. Der folgende Aufruf umfasst die Regressionen für Zielorganisation, Vererbung, Vorschau, Freigabe des Analyseauftrags, Empfängerdokumente und die beiden Austauschformate.

```sh
./mvnw -pl taxonomy-app -am package -DskipITs \
  -Dtest=OrganizationFragmentPreferencesTest,ArchitectureEditorControllerTest,CatalogueAnalysisPreviewControllerTest,SelectedArchitectureAdmissionModelTest,ReferenceWorkflowPathTest,RetainedCatalogueHybridTest,DecisionRequirementEvidenceReportTest,SnapshotFragmentImplementationsTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

Der vorhandene UI-Abnahmelauf prüft außerdem den vollständigen Weg im Chromium-Profil `primary-architect-chromium` einschließlich des früheren Entwurfsstands. Bei einem erfolgreichen Durchlauf enthält das Prüfartefakt `organization-fragment-reuse` die Antworten sowie Aufnahmen von Editor und Vorschau. Nach dem regulären Paketbau lässt sich dieses Profil gezielt starten.

```sh
TAXONOMY_UI_SUITE=primary TAXONOMY_UI_PROFILE_FILTER=primary-architect-chromium \
  ./mvnw -B -f .github/ui-verification-pom.xml verify -Pshard
```
