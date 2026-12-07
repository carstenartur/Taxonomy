# Beschaffung – Berichtsvorlage, Zuschlagswirkung und Rückgabe

Am 7. Dezember 2026 hat die native Portfolioanalyse die Vorlage des begründeten Bewertungsberichts belegt. Der vollständige Zuschlagsweg und die verpflichtende Rückgabe bei Ablehnung bleiben nach 16 tatsächlichen Modellaufrufen fachlich offen. Der aktuelle Entwurf erfüllt 0 von 2 vollständigen Referenzpfaden.

| Kriterium | Vorheriger nativer Kandidat | Neuer nativer Lauf | Beleg im neuen Snapshot |
|---|---|---|---|
| PROC-AWARD | PARTIAL | PARTIAL | Bewertung als Eingangszustand, geprüfte Berichtserstellung und Vorlage. Die dokumentierte Entscheidung mit Zuschlagswirkung erscheint nur als offener END-Vorschlag. |
| PROC-RETURN | MISSING | PARTIAL | Zwei Verifikationen prüfen dieselbe Empfangsseite unter bestätigter Ablehnung. Die Übergabe der Leitung, ein anschließender identischer Berichtszustand und die Verbindlichkeit des Rückwegs fehlen. |
| Örtliche Wertgrenzen | Offen erfasst | Offen erfasst | Die Quellentscheidung bleibt in beiden Ständen der Anforderung zugeordnet. |

## Vergleich

Die Ausgangsdatei und die beiden fachlichen Kriterien stammen aus dem bestehenden Prüfdrehbuch. `ReferenceBudgetCampaignTest` hat die getrennt gespeicherten Snapshots bewertet und identische Auftragsparameter, Quellenhash, Katalogfingerprint, Anbieter, Modellkennung, BP/IP-Suchraum und Budget geprüft. Der Auftrag erlaubte einen beobachteten Abschnitt mit 16 Aufrufen und höchstens 64 kumulierte Aufrufe. Der neue Snapshot enthält vier Elemente und zwei gerichtete Architekturbeziehungen. Weitere 19 Suchaufgaben stehen aus. Die Aufgaben lassen sich nativ fortsetzen. Für den Vorher-nachher-Vergleich zählt der jeweils erste Abschnitt.

| Merkmal | Vorheriger Kandidat vom selben Tag | Neuer Lauf |
|---|---|---|
| Nativer Anwendungscommit | `fcf741f2e555f9e71c2d0369f18f535914a9626d` | `a9a2c79daa368ccc6af41b58f6210ec05ce44260` |
| Snapshot | `ae334973-6314-4c6d-8d1f-30226ca683d3` | `43369952-6578-4c40-a718-1c79bdd15144` |
| Modell | CUSTOM_OPENAI / assistant-path-review | CUSTOM_OPENAI / assistant-path-review |
| Frisch zugestellte Antworten | 16 | 16 |
| Zeit von Auftragsbeginn bis zur Beobachtung des Snapshots | 274,992 s | 170,819 s |
| Davon Wartezeit des Modell-Relays | 268,874 s | 163,936 s |
| Nativer Status | PARTIAL | PARTIAL |

Ein frischer Assistant hat die Anfragen des neuen Laufs anhand der übermittelten Nachrichten beantwortet. Er erhielt keinen Zugriff auf Referenzkriterien oder frühere Antworten aus dem Vergleichsarm. Der implementierende Assistant hat anschließend den neuen Stand anhand des unveränderten Orakels geprüft. Die früheren, verblindeten Urteile wurden aus dem bestehenden Archiv übernommen. Eine menschliche Fachabnahme steht aus. Aus den beiden Einzelläufen lässt sich keine allgemeine Erfolgs- oder Laufzeitverbesserung ableiten.

[Ursprungstext](../fragment-reuse/source-pilots/PROC-001.txt) · [Prüfkriterien](../reference-path-oracles/PROC-001.json) · [Vorheriger nativer Lauf](../building-blocks-and-quality-2026-12-07/README.md) · [Maschinell geprüfter Paarvergleich](paired-evaluation.json)

## Fachlicher Befund

**Berichtsvorlage.** Das bewertende Gremium erzeugt den begründeten Bericht über `BP-1964 PRODUCES IP-1158`. Die zuständige Leitung nimmt ihn über `BP-1101 CONSUMES IP-1158` entgegen. Der zweite operative Übergang verläuft vom Informationsprodukt zum konsumierenden Prozess. Beide Verifikationen sind REQUIRED. Der Ausgangszustand der ersten ist wortgleich mit dem Eingangszustand der zweiten. Die ursprüngliche Pflichtquelle identifiziert den Bericht und die zuständige Leitung. Das Pronomen „Es“ verweist auf das Gremium im unmittelbar vorhergehenden Satz. Die Belege 9 und 10 tragen denselben Akteur, dasselbe Objekt und dieselbe Quellstelle.

**Zuschlag.** Der offene END-Vorschlag beschreibt die Aufnahme des Berichts in den Vergabeprozess sowie Dokumentation und Erteilung als Wirkung. Die Suche hat keinen START für die Entscheidung und keinen eigenständig bestätigten Übergang zur Zuschlagserteilung gefunden. Die bestätigte Aufnahme eines Bewertungsberichts belegt keine dokumentierte Entscheidung der Leitung. Eine dokumentierte Entscheidung allein genügt ebenfalls nicht für den ausdrücklich geforderten Zuschlagszustand.

**Rückgabe.** Beide Empfangsverifikationen tragen `handoffConfirmed=true` und denselben expliziten Guard „Lehnt die Leitung die Empfehlung ab“ mit `holds=true`. Sie betreffen dieselbe Katalogkante `BP-1964 CONSUMES IP-1158`, beide sind OPTIONAL. Die Quelle verlangt den Rücklauf unter dieser Bedingung. Der vorgeschlagene Start bei der Leitung ist offen und benutzt `BP-1101 PRODUCES IP-1158`. Eine Erzeugung belegt keine Rückgabe des bereits vorgelegten Berichts. Außerdem passt der angebotene Start-Ausgangszustand zu keinem der beiden Empfangs-Eingangszustände. Im finalen Diagramm erscheinen nur die beiden erforderlichen Beziehungen der ersten Vorlage.

## Erneute Prüfung desselben gespeicherten Ergebnisses

Der unveränderte Snapshot und der native JSON-Entscheidungsbericht enthalten für alle drei Workflow-Schritte den damaligen Projektionszustand OPEN. Der getrennte, rein lesende Durchlauf mit Commit `4771465` rekonstruiert das Belegregister aus beiden Originalen. Er prüft den vollständigen Originaltext und erhält in beiden Fällen dieselben Ergebnisse.

| Workflow-Schritt | Nativ gespeichert | Aus denselben Belegen erneut abgeleitet | Belegindizes |
|---|---|---|---|
| Übergabe des Bewertungsberichts | OPEN | DESIGN_SUPPORTED | 9, 10 |
| Dokumentierte Zuschlagsentscheidung | OPEN | OPEN | Keine |
| Rückgabe zur Überarbeitung | OPEN | OPEN | Keine |

Die Projektion prüft Rollenbindungen, Katalog- und Übergaberichtung, Akteur, konkretes Dokument, Empfänger und die exakte Zustandsverbindung. Entfernt die Ansicht einen erforderlichen Endpunkt oder ändert sich der Bericht beim Übergang, bleibt die betroffene Pflicht offen. Bei einer Ablehnung müssen zusätzlich deren bestätigte Polarität und der geforderte Empfänger stimmen. Die Projektionskorrektur ändert keine historischen Dateien und bestätigt keinen der beiden vollständigen Referenzpfade.

Alle zwölf tatsächlich ausgelieferten Dateien sind mit Größe und SHA-256 erfasst. Der JSON-Bericht und beide Austauschmanifeste referenzieren den beobachteten Snapshot. Für den ArchiMate-XML-Inhalt und das Visio-VSDX stimmen die inneren SHA-256-Werte mit dem jeweiligen Manifest überein. Eine manuelle Öffnung dieser konkreten Exporte in Archi oder Visio wurde für diesen Lauf nicht vorgenommen.

[Projektions- und Exportvergleich](projection-and-exports.json) · [Lesender Vergleich für einen Snapshot oder JSON-Bericht](ReviewProjection.java) · [Native Erfassung mit Originalanfragen, Antworten, Zustellbelegen, Snapshot, Urteil und Exporten](native-evidence.tar.xz)

## Separater Diagnoselauf bis zur Budgetgrenze

Ein zweiter nativer Auftrag hat dieselbe Quelle, denselben Katalog, dieselbe Modellkennung und denselben Anwendungsgitbaum verwendet. Die sechs Feature-JARs und das Plugin sind bytegleich mit dem ersten Versuch. Das neu gepackte Spring-Boot-Archiv hat eine eigene SHA-256-Prüfsumme. Der JUnit-Launcher hat dieselbe kompilierte `NativeReferencePortfolioSessionTest`-Klasse mit vier erlaubten Abschnitten ausgeführt. Für jeden der 64 HTTP-Aufrufe liegt ein frischer Zustellbeleg vor. Der erste Abschnitt dieses Laufs hat eigene Modellantworten und eine eigene Snapshot-ID.

| Verbrauchte Modellaufrufe | Zeit seit Auftragsbeginn | Elemente / Kanten | Bestätigter Ablauf der Berichtsvorlage | Vollständige Referenzpfade |
|---|---:|---:|---|---:|
| 16 | 173,097 s | 3 / 1 | Empfang bestätigt, Beginn offen | 0 / 2 |
| 32 | 258,137 s | 6 / 2 | Berichtserstellung und Empfang verbunden | 0 / 2 |
| 48 | 325,687 s | 6 / 2 | Berichtserstellung und Empfang verbunden | 0 / 2 |
| 64 | 401,745 s | 6 / 2 | Berichtserstellung und Empfang verbunden | 0 / 2 |

Die Empfangsprüfung wurde in diesem Durchlauf von beiden Enden derselben Kante vorgenommen. Katalogrichtung und tatsächliche Flussrichtung, Anfangs- und Endzustand, Akteur, Quelle und Objekt sind nach Normalisierung identisch. Commit `226363b` erkennt diese doppelte Bestätigung derselben Übergabe. Die gespeicherten Schritte bleiben unverändert. Bei 16 ergibt die erneute Prüfung dreimal OPEN. Ab 32 sind ausschließlich die Belege 16 und 14 der Berichtsvorlage zugeordnet. Diese Zuordnung stimmt beim letzten Snapshot und beim ausgelieferten JSON-Entscheidungsbericht überein. Beim ersten Paarvergleich ergibt derselbe Code weiterhin die Belege 9 und 10.

Der Ablehnungszweig hat zwei bedingte, optionale Prüfungen für den Empfang beim Gremium. Die Bezeichnungen START und END in diesen Vorschlägen betreffen dieselbe operative Richtung vom Bericht zum Gremium. Sie bilden keinen Weg von der Leitung zum Gremium. Die vorgeschlagene Zuschlagserteilung hat bis zum vierten Abschnitt keine zugeordnete, bestätigte Übergabe. Die reguläre Fortsetzung meldet am Ende `TOTAL_CALL_BUDGET: 64/64`; sechs Suchaufgaben sind ungeklärt. Die örtlichen Wertgrenzen bleiben beim ursprünglichen Entscheidungsträger.

[Vier Snapshots, Zustellbelege und letzte Exporte](extended-native-evidence.tar.xz) · [Erneut geprüfte Schritte und Exporthashes](extended-review.json) · [Auswertung der vier Abschnitte](extended-evaluation.json)

## Neu gespeicherter Snapshot und neu ausgelieferte Exporte

Der reguläre Portfolioauftrag wurde mit dem gepackten Anwendungscode von `226363b` (`da6e495` auf GitHub, identischer Git-Baum) noch einmal gegen die echten REST-Endpunkte ausgeführt. Er legte eine neue Version und den Snapshot `d357531e-5021-4f2f-a661-779c6f9bd824` im separaten Testprojekt an. Hierfür wurden die bereits erfassten Antwortinhalte des ersten 16er-Versuchs erneut zugestellt. Für alle 16 Anfragen stimmten die vollständigen Rollenmeldungen und Modellparameter überein. Die Schemas wurden bis auf die Reihenfolge von JSON-Objektschlüsseln und der Feldnamen in `required` vollständig abgeglichen. Das Archiv enthält die Zuordnung der tatsächlichen HTTP-Anfragen. Dieser Test bestätigt Speicherung und Auslieferung mit einem reproduzierbaren Modelleingang. Er fügt keine unabhängigen Modellantworten hinzu.

Die 153 Quellen- und Relationsbelege, das Pflichtenregister und die funktionalen Flüsse stimmen mit dem ursprünglichen Snapshot überein. Im **neu gespeicherten Snapshot** und im **neu ausgelieferten deutschen JSON-Entscheidungsbericht** stehen nun tatsächlich `reportSubmission=DESIGN_SUPPORTED [9,10]`, `documentedAward=OPEN []` und `returnForRevision=OPEN []`. Der neue Snapshot ist weiterhin PARTIAL. Alle zwölf Auslieferungen wurden erfasst. Beide Austauschpakete tragen die neue Snapshot-ID; die Prüfsummen ihres inneren ArchiMate-XML bzw. VSDX stimmen mit den Manifesten überein.

[Schreibender Nachweis mit Modell- und Exportprüfsummen](native-recorded-replay.json) · [Neue Originaldateien, Abgleich und Zustellbelege](native-recorded-replay.tar.xz)

## Zweite unabhängige fachliche Beurteilung

Ein zweiter Assistant hat den Snapshot des Paarlaufs mit 16 und den letzten Snapshot des Diagnoselaufs mit 64 Aufrufen anhand des Originaltexts und des unveränderten Orakels blind beurteilt. Beide Gutachten stufen den Zuschlagsweg als PARTIAL ein. Sie stimmen darin überein, dass die Wertgrenzen offen bleiben und der Entwurf die erforderliche Rückgabe bei Ablehnung nicht erfüllt.

Bei der Rückgabe legt der implementierende Prüfer den belegten bedingten Empfang als Teilpfad aus und vergibt PARTIAL. Der unabhängige Prüfer bewertet dieselbe Modellierung als CONFLICTING. Nach eingetretener Ablehnung ist die Rückgabe verpflichtend; die verifizierten Empfangsbeziehungen kennzeichnen sie auch dann als OPTIONAL. Die Kennzeichnungen drücken unterschiedliche Bewertungen der Verbindlichkeit aus. Beide Urteile bleiben mit ihren Belegstellen erhalten. Die vollständige fachliche Abnahme bleibt bei beiden Prüfungen offen.

[Unabhängige Beurteilung mit Teilbefunden und Belegstellen](independent-review.json)

## Überprüfung nach dem Code-Review

Der geprüfte Code in `38c0059` ordnet die drei zugelassenen Entscheidungsformen *schriftlich*, *dokumentiert* und *unterzeichnet* ihren Nachweisen zu. Bei „erteilt“ oder „bewirkt“ folgt auf diesen Nachweis ein erteilter Zuschlag. Bei „bestätigt“ folgt eine bestätigte Zuschlagswirkung. Quellen, die ausschließlich die Dokumentation oder Unterzeichnung verlangen, erhalten die entsprechende Entscheidungsprüfung. Ein mündlicher Entscheid oder eine fehlende qualifizierte Entscheidung trägt keinen Zuschlag. Die Regressionen prüfen alle neun Kombinationen und jeweils unzureichende oder vertauschte Endzustände.

Bei der Vorlage vergleicht die Projektion erst sämtliche unabhängig bestätigten Zustandsübergänge an den gebundenen Endpunkten. Ein zugleich bestätigt eingegangener und widerrufener Bericht bleibt offen. Identische Bestätigungen von beiden Enden einer Kante unterstützen weiterhin genau eine Übergabe. Ein fehlendes abschließendes Satzzeichen ist nur bei übereinstimmender Quellstelle zulässig. Eine kürzere inhaltliche Teilpassage gilt weiterhin als unzureichend. Ein am richtigen Ort zitierter Gegenbeleg behält seine Wirkung auch ohne abschließenden Punkt.

Alle 302 Domänentests bestanden. Der lesende Vergleich des Original-Paarlaufs, der vier Stände des Diagnosearms und der gespeicherten Wiedergabe, jeweils einschließlich des ausgelieferten JSON-Berichts, ergibt an allen neun geprüften Dateien dieselben fachlichen Befunde wie vor der Korrektur. [Prüfsummen und Ergebnisse der neun Vergleiche](review-follow-up.json)

Der abschließende schreibende Test verwendete die regulär gepackte Fassung von `38c0059` und hat einen weiteren Snapshot `a835583f-a401-4542-960c-d6ca424709e4` erzeugt. Auch dort und im tatsächlich ausgelieferten JSON-Bericht sind die drei Zustände DESIGN_SUPPORTED [9,10], OPEN und OPEN gespeichert. Alle 153 Belege, die Pflichten und die funktionalen Flüsse entsprechen dem Original. Alle 16 gespeicherten Antworten wurden nach dem vollständigen Abgleich erneut zugestellt. Die zwölf finalen Exporte beziehen sich auf den neuen Testlauf. Die wiederholte Zustellung erhöht die Zahl der frischen Modellbeobachtungen nicht.

[Endgültiger Schreib- und Exportvergleich](reviewed-native-replay.json) · [Originaldateien des abschließenden Durchlaufs](reviewed-native-replay.tar.xz)

## Reproduktion

Das Archiv in ein frisches Verzeichnis entpacken. `PROC-001/V1/1/snapshot.json` und `PROC-001/V1/exports/report.json` sind die Originaldateien. `inputs.json` nennt den Anwendungsbaum und die SHA-256-Prüfsummen der eingesetzten Distribution. Der kompilierte Java-25-Testklassenpfad von `taxonomy-analysis` sowie die aktuellen Klassen aus `taxonomy-domain/target/classes` genügen für den lesenden Vergleich. Von der Repositorywurzel aus beispielsweise:

```bash
java -cp "taxonomy-domain/target/classes:$ANALYSIS_TEST_CLASSPATH" \
  docs/testing/procurement-workflow-2026-12-07/ReviewProjection.java \
  "$CAPTURE/PROC-001/V1/1/snapshot.json" \
  docs/testing/fragment-reuse/source-pilots/PROC-001.txt
```

Für den Bericht den ersten Datenpfad durch `$CAPTURE/PROC-001/V1/exports/report.json` ersetzen. Der Vergleich gibt die Prüfsumme der Eingabedatei, den Quellenhash sowie die gespeicherten und erneut abgeleiteten Workflow-Schritte aus.
