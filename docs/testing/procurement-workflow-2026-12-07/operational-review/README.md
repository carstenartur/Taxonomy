# Fachliche Prüfung der operativen Vergabeschritte

## Erste Fassung

Zwei getrennte Assistants haben einen operativen Entwurf erstellt und geprüft. Der Entwurf beschreibt eine dokumentierte Entscheidung und die Rückgabe desselben Berichts. Die unabhängige Prüfung lässt beide vollständigen Referenzpfade offen.

| Schritt | Ergebnis im Belegregister | Fachlicher Befund |
|---|---|---|
| Bericht vorlegen | DESIGN_SUPPORTED, Belege 9 und 10 | Das Gremium erstellt den begründeten Bewertungsbericht. Die zuständige Leitung empfängt ihn. Beide Belege stammen aus dem gespeicherten nativen Vergabefall. |
| Zuschlag erteilen | OPEN | Der Entwurf verbindet die dokumentierte Entscheidung mit dem Zuschlag. Sein Zwischenzustand unterscheidet die Zustimmung der Leitung nicht von einer dokumentierten Ablehnung. Die Katalogbeschreibung nennt eine schriftliche Empfehlung und einen formellen Zuschlag, aber keine Dokumentation der positiven Entscheidung durch die Leitung. |
| Zur Überarbeitung zurückgeben | OPEN | Der Entwurf verlangt die Rückgabe nach Ablehnung. Er nennt den Bericht im Text. Die konkreten Übergänge laufen innerhalb von BP-1101 und dann von BP-1101 an BP-1964. Die unabhängige Prüfung sieht keinen belegten Versand und Empfang des vorhandenen Berichts. |

Das Eingabematerial ist der gespeicherte Snapshot `a835583f-a401-4542-960c-d6ca424709e4` mit 153 Quellen- und Relationsbelegen. Die Auswahl der drei Beteiligten stammt aus der damaligen Analyse. BP-1101 ist „Award Contract“, IP-1158 ist „Evaluation Reports“ und BP-1964 ist „Select Supplier“. Die 16 historischen Relationsantworten wurden in diesem Versuch weder wiederholt noch zum neuen Aufrufbudget gezählt.

Die regulären Java-Komponenten `RelationSearchProtocol` und `OpenAiCompatibleGateway` haben zwei neue HTTP-Anfragen an das Projekt-Relay gesandt. Ein Assistant hat nur die Entwurfsanfrage erhalten. Ein zweiter hat die Prüfanfrage mit dem tatsächlichen Vorschlag und der Originalanforderung erhalten. Beide antworteten durch das lokale OpenAI-kompatible Relay. Die Anwendung hat die unabhängigen Urteile und ihren Bezug zum konkreten Vorschlag geprüft. Das gespeicherte Ergebnis dieser lesenden Prüfung trägt keinen neuen Portfolio-Snapshot und keine menschliche Freigabe.

[Beide Urteile und berechnete Workflow-Schritte](v1/result.json) · [Quelle, Commit, Prüfsummen und Zustellbelege](v1/manifest.json) · [HTTP-Anfragen](v1/requests) · [Antworten](v1/responses) · [Zustellbelege](v1/receipts) · [Ursprünglicher Portfolio-Snapshot](../reviewed-native-replay.json)

## Zweite Fassung mit positiver Entscheidung

Ein weiterer Assistant hat den Entwurf aus derselben Originalanforderung und denselben drei realen Katalogbeschreibungen erstellt. Ein vierter Assistant hat ausschließlich die neue Prüfanfrage beurteilt. Beide operativen Entwürfe erhalten im zweiten unabhängigen Urteil SUPPORTED. Die Verknüpfung mit den 153 ursprünglichen Belegen unterstützt den Zuschlagsweg und zeigt einen Widerspruch im Rückweg. **Damit trägt dieses Belegregister einen von zwei vollständigen Referenzpfaden.** Die örtlichen Wertgrenzen bleiben offen.

| Schritt | Ergebnis auf dem unveränderten historischen Register | Grundlage |
|---|---|---|
| Bericht vorlegen | DESIGN_SUPPORTED | Die Belege 9 und 10 zeigen Erstellung und Eingang des begründeten Berichts. |
| Zuschlag erteilen | DESIGN_SUPPORTED | Im Prozess BP-1101 geht der Erteilung des Zuschlags eine ausdrücklich positive, dokumentierte Entscheidung voraus. Der Prüfverweis `87a10dda…` identifiziert diesen konkreten operativen Entwurf. Die Berichtsvorlage ist seine Voraussetzung. Es gibt keinen direkten Relationsbeleg, der aus der Empfehlung einen Zuschlag macht. |
| Bericht zurückgeben | CONFLICT | Der neue Entwurf verlangt bei Ablehnung den Versand und die Entgegennahme desselben Berichts zur Überarbeitung. Im ursprünglichen Register bezeichnet Beleg 11 den Empfang beim Gremium auch nach eingetretener Ablehnung als OPTIONAL. Dieser Gegenbeleg bleibt trotz positiver Entwurfsprüfung wirksam. |

Der zweite Entwurf setzt die negative Entscheidung nicht mit der positiven gleich. Die Kombination `DECISION_TO_AWARD_RECORDED → AWARD_GRANTED` belegt bei passendem Akteur und passender Quelle die geforderte Wirkung. In acht Varianten derselben Speicherung wurde ausschließlich der Zwischen- oder Endzustand verändert. Neutrale Aufzeichnung, dokumentierte Ablehnung, allein nachgewiesene Unterzeichnung oder bloße Bestätigung des Zuschlags bleiben nach den semantischen Regeln offen. In allen Varianten blieb das positive Prüfurteil erhalten und jede Variante erhielt eine gültige eigene Entwurfskennung.

Die Rückgabe ist im operativen Modell ein Versand von BP-1101 an BP-1964 und die anschließende Entgegennahme innerhalb von BP-1964. Der Text des Vorschlags identifiziert den bestehenden Bericht. Der Prüfer hält diesen Ablauf als geforderte Gestaltung für vollständig. Die Katalogprüfungen des gespeicherten Laufs belegen weiterhin keine verpflichtende Übermittlung und Entgegennahme desselben Informationsprodukts. Aus dem positiven Entwurfsurteil folgt keine neue Katalogkante und keine Aussage über einen tatsächlich bearbeiteten Vergabefall.

Das Projekt-Relay hat zwei neue Antworten zugestellt. Die ursprüngliche Antwort des zweiten Prüfers ist zusätzlich als ungekapseltes JSON enthalten. Deren Bytes entsprechen exakt dem später zugestellten Nachrichteninhalt. Ein frischer JVM-Prozess mit dem abschließenden Backendstand `006ac39` hat beide vollständig abgeglichenen Antworten erneut zugestellt und dieselben Belege, Zustände und dieselbe Entwurfskennung abgeleitet. Diese Wiederholung enthält null neue Modellantworten.

Der anschließende Code-Review hat die Prüfung der Berichtsidentität und des Akteurs verschärft. Auch mit diesem Stand blieben das vollständige native Ergebnis und der Entwurfsverweis nach erneutem Abgleich beider Nachrichten identisch. [Geprüfter Stand und Belege](v2/review-hardening.json)

[Zweiter Entwurf, unabhängiges Urteil und zugehörige Belege](v2/result.json) · [Herkunft und Prüfsummen](v2/manifest.json) · [Originalantwort des zweiten Prüfers](v2/reviewer-original.json) · [Acht kontrollierte Gegenproben](v2/award-alternatives.json) · [Nachweis der Wiederholung](v2/final-replay/manifest.json)

## Nativer Portfolioauftrag mit gespeicherter Architektur

Der authentifizierte Portfolioauftrag hat den Snapshot `06986a8b-fcc5-4732-b263-dbb65212a867` gespeichert und zwölf Empfängerdateien ausgeliefert. **Der Zuschlagsweg ist im gespeicherten Ergebnis und im deutschen Entscheidungsbericht belegt. Die Rückgabe zur Überarbeitung bleibt OPEN.** Der Kataloggraph hat vier Elemente und zwei Beziehungen. Zusätzlich enthält das Belegregister den unabhängig geprüften operativen Entwurf mit eigener Kennung. Der Auftragsstatus lautet PARTIAL.

| Pflicht | Gespeicherter Zustand | Nachweis im Auftrag |
|---|---|---|
| Gremium legt der Leitung den begründeten Bericht vor | DESIGN_SUPPORTED | Die Originalbelege 9 und 10 verbinden Erstellung und Empfang desselben Berichts. |
| Dokumentierte Zustimmung der Leitung erteilt den Zuschlag | DESIGN_SUPPORTED | Aus dem vorgelegten Bericht entsteht bei BP-1101 ausdrücklich die dokumentierte positive Entscheidung. Erst daraus folgt der Zuschlag. `8e69de3f…` verweist auf den geprüften Entwurf. Die Voraussetzung verweist auf 9 und 10, die Liste direkter Relationsbelege ist leer. |
| Weiterleitung desselben Berichts bei Ablehnung, Eingang beim ursprünglichen Gremium | OPEN | Das operative Gutachten bejaht den vorgeschriebenen Rückweg. Die konkrete Relationsprüfung lehnt eine neue Berichtserzeugung ab. Sie erkennt IP-1158 als passenden Gegenstand, bestätigt jedoch keine verpflichtende Entgegennahme durch das Gremium zur Überarbeitung. |
| Örtliche Wertgrenzen | Offen | Das Belegregister bewahrt die Quellentscheidung mit „Die örtlichen Wertgrenzen bleiben offen.“ (Zeichen 432–472). |

Zehn der 16 HTTP-Anfragen stimmten mit früheren Anfragen in Modellparametern, vollständigen Rollenmeldungen und Schema überein. Das Projekt-Relay hat genau die zugehörigen Antworten erneut zugestellt. Die beiden operativen Anfragen verwendeten im vollständigen Auftrag andere Auftragstexte als die getrennte Prüfung oben. Für sie liegen zwei neue Antworten unterschiedlicher Assistants vor. Weitere vier neue Antworten behandeln die bedingten Katalogbeziehungen. Zusammen sind sechs Antworten in diesem Portfolioauftrag frisch. Einsatz einer externen Anbieter-API und menschliche Abnahme waren nicht Teil der Prüfung.

Der geänderte Prüfer erhält im neuen Lauf keinen bestätigten optionalen Empfang unter Ablehnung. Deshalb trägt dieses Register OPEN für den Rückweg. Im früheren Register führte gerade ein solcher bestätigter Widerspruch zu CONFLICT. Beide Einträge beziehen sich auf die Belege ihres jeweiligen Laufs. Der neue Auftrag ist nach 16 Anfragen fortsetzbar. Die 64er-Grenze wurde in diesem Auftrag nicht ausgeschöpft.

Die regulären HTTP-Endpunkte lieferten den gespeicherten Snapshot, den Entscheidungsbericht und beide Austauschpakete. Die Prüfsummen der ArchiMate-XML und der Visio-VSDX stimmen mit ihren Paketmanifesten überein. Im Architektur-PDF, in den beiden Word-Berichten und im HTML-Entscheidungsbericht steht der Hinweis auf den fachlichen Ablaufentwurf. CSV und XLSX des Entscheidungsberichts führen die operative Entwurfskennung und den positiven Entscheidungszustand. Eine erneute Ableitung mit dem nachfolgenden Prüfstand `c81fb45` ergibt aus gespeichertem Snapshot und ausgeliefertem JSON-Bericht dieselben drei Zustände und Belegstellen.

[Originaldateien, Nachrichten und Zustellbelege](portfolio/native-capture.tar.xz) · [Integrationsstand, Prüfsummen und Zustände](portfolio/manifest.json) · [Textprüfung der Empfängerdateien](portfolio/rendered-exports.json) · [Projektion aus dem gespeicherten Snapshot](portfolio/reviewed-snapshot.json) · [Projektion aus dem gelieferten Entscheidungsbericht](portfolio/reviewed-report.json)

## Darstellung der vorgemerkten Textstelle in den Empfängerdateien

Am 8. Dezember 2026 wurden die betroffenen Empfängerdateien mit den geänderten Renderern und den gespeicherten Eingaben von Snapshot `06986a8b-fcc5-4732-b263-dbb65212a867` erneut erzeugt. Das [Originalarchiv](portfolio/native-capture.tar.xz) enthält den Snapshot, den ausgelieferten JSON-Entscheidungsbericht und alle zwölf Originalexporte. Die SHA-256-Werte der zwölf Originaldateien stimmten mit dem Manifest überein.

Auf Seite 2 des ursprünglichen Architektur-PDF stand derselbe Satz zur Zuschlagsentscheidung unter „Modellnachweis vorhanden“ und unter „Im Entwurf offen“. Im Register teilen sich zwei Einträge den UTF-16-Zeichenbereich `[267, 336)`. Der Ablaufentwurf belegt die dokumentierte positive Entscheidung. Die automatisch vorgemerkte Textstelle für die Pflichtenerfassung trägt den Ursprung `SOURCE_CANDIDATE` und hat keine eigenen Prüfnachweise.

Die Empfängerdateien wurden offline durch direkten Aufruf der Renderer aus den Berichts- und Diagrammdaten der gespeicherten JSON-Dateien erzeugt. Das PDF verwendet die deutschen Katalogbezeichnungen und den Titel des archivierten SVG. Der ursprüngliche HTTP-Abruf ist im oben verlinkten Originalarchiv erhalten. Im [erneut erzeugten Architektur-PDF](portfolio/PROC-001-Pflichtenerfassung.pdf) zeigt Seite 2 die belegte positive Entscheidung, die offene Modellzuordnung für den Rückweg und den gesonderten Eintrag „Zur Pflichtenerfassung vorgemerkte Textstelle“. Seite 1 enthält die vollständige Anforderung einschließlich der offenen örtlichen Wertgrenzen. Die Prüfsumme dieses PDF lautet `4046afb1ddf9928eea6246a3c10da6d867835d5cef517dbaf3454e01d7d30318` (SHA-256).

| Empfängerdatei | Prüfung beim Wiederexport |
|---|---|
| Architektur-PDF | 9 A4-Seiten mit Poppler gerendert. Beschriftungen und Zitate auf Seite 2 visuell und als Text kontrolliert. |
| Word-Architekturbericht und Word-Entscheidungsbericht | Mit LibreOffice als 10 bzw. 14 A4-Seiten gerendert. Auf Seite 10 des Architekturberichts stehen zwei Glossareinträge mit ihren Quellen und Rückverweisen. Beide unterscheiden die vorgemerkte Textstelle vom belegten Zuschlagsschritt und lassen den Rückweg offen. Die Suchbudgetmeldung erscheint auf Deutsch. |
| HTML-Entscheidungsbericht | In Chromium geöffnet. Die Pflichtenerfassung ist gesondert beschriftet. Die Berichtsvorlage, die positive Zuschlagsentscheidung und der offene Rückweg sind im gerenderten Text erkennbar. |
| CSV und Excel des Entscheidungsberichts | Als CSV bzw. XLSX geöffnet. Die Pflichtzeile enthält in beiden Formaten `duty_origin=SOURCE_CANDIDATE`, `status=OPEN`, den Originalsatz und `[267, 336)`. |

Ein eigener [Empfängertest mit Archi](portfolio/archi-receiver-check.json) verwendete das ArchiMate-Austauschpaket des ursprünglichen HTTP-Abrufs. Bei beiden Exporten blieben vier Modellelemente, zwei gerichtete Beziehungen und zwei Sichten samt ihrer Geometrie erhalten. Bei 20 von 169 Eigenschaften normalisierte der XML-Rundlauf den Leerraum, darunter Absatzumbrüche. Beim erneuten Einlesen in Taxonomy lehnte der geprüfte Importer die von Archi geschriebene Datei ab. Archi hatte sieben Attribute `xml:lang` weggelassen und die zugehörigen Texte erhalten.

Das ursprüngliche Register umfasst acht nummerierte Passagen. Die achte enthält nur den abschließenden Zeilenumbruch. Das neu gerenderte PDF, beide Word-Berichte und der HTML-Bericht zählen drei von sieben inhaltlichen Textpassagen mit Belegen. Vier inhaltliche Passagen haben keinen zugeordneten Beleg. Derselbe Zählstand wurde in der Live- und Portfolioansicht mit dem archivierten JSON geprüft. Die acht Originalpassagen behalten ihre Nummern und Zeichenbereiche. Die PDF-Probe oben ist weiterhin gültig. Ein Vergleich des erneut gerenderten PDF mit der Probe ergab denselben Seiteninhalt als Text und dieselbe Rasterdarstellung auf der entscheidenden Seite 2.

Die zweisprachige Regression für Quellkandidaten und offene Modellpflichten lässt sich lokal ausführen:

```sh
./mvnw -pl taxonomy-reporting -am -Dtest=PdfSnapshotEvidenceTest,DecisionRequirementEvidenceReportTest -Dsurefire.failIfNoSpecifiedTests=false test
```

## Reproduktion

`NativeOperationalCapture.java` liest den unveränderten Snapshot und Originaltext. Es übernimmt die bereits fachlich eingeschätzten Katalogfunktionen und den zugelassenen Architekturbaustein. Der produktive Protokollcode formuliert die beiden Anfragen. Nach deren Beantwortung verknüpft die produktive Projektion den überprüften Entwurf mit dem ursprünglichen Belegregister. Der Versuch schreibt das Ergebnis als JSON. Für eine Wiederholung wird der Testklassenpfad von `taxonomy-analysis` mit den Klassen des jeweiligen Anwendungsstands und ein auf Port 18453 laufendes `InteractiveCompletionRelay` mit Modellkennung `assistant-path-review` benötigt. Die Ausführung mit dem unten angegebenen Klassennamen erhält Snapshotpfad, Textdatei und Ausgabepfad als Argumente.

```bash
javac -cp "$ANALYSIS_TEST_CLASSPATH" -d "$CLASSES" NativeOperationalCapture.java
java -cp "$CLASSES:$ANALYSIS_TEST_CLASSPATH" \
  com.taxonomy.analysis.relations.NativeOperationalCapture \
  "$CAPTURE/PROC-001/V1/1/snapshot.json" \
  "$REPO/docs/testing/fragment-reuse/source-pilots/PROC-001.txt" "$RESULT"
```

Für die zweite Fassung ist das vierte Argument `source-duty-candidates-v9`. Die acht Gegenproben lassen sich mit `CheckAwardEffect.java` wiederholen. Die drei Argumente sind historischer Snapshot, `v2/result.json` und Originalanforderung.


Der vollständige Portfolioauftrag lässt sich offline anhand der beiden Archive prüfen. `native-capture.tar.xz` in das Verzeichnis `$CURRENT` und das ältere `../native-evidence.tar.xz` in ein eigenes Verzeichnis `$ORIGINAL` entpacken. Die folgende Prüfung liest die Dateien, vergleicht alle erneut zugestellten Anfragen und Antwortinhalte und prüft die Exporte gegen den neuen Snapshot. Sie verwendet Java 25 und Jackson aus dem oben verwendeten Test-Classpath. `--expect` vergleicht die ermittelten Fallzahlen, Snapshot-Daten und SHA-256-Prüfsummen aller zwölf Exporte mit dem archivierten Befund. Bei mehrstufigen Wiederholungen können am Ende des Aufrufs weitere entpackte Vorgängerarchive in absteigender zeitlicher Reihenfolge angegeben werden. Die Prüfung verfolgt jeden Verweis bis zur ursprünglich für die jeweilige Anfrage erstellten Antwort.

```bash
java --class-path "$ANALYSIS_TEST_CLASSPATH" portfolio/VerifyCapture.java \
  "$CURRENT" "$ORIGINAL" "$REPO/docs/testing/fragment-reuse/source-pilots/PROC-001.txt" \
  --expect portfolio/manifest.json
```
