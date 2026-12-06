# MED-004 im nativen Portfolio

Die Aufnahme verwendete den vollständig erhaltenen Text aus [MED-004.txt](MED-004.txt) einschließlich des letzten Zeilenumbruchs. Der SHA-256-Wert ist `6b0b9d75dbcb1f43f7e4bc505263cf3f35c18e71382dd60f64f6ffd5b1e31a36`. Die Bereitstellung beruhte auf dem Produktstand von `ca8e89a9`. Der lokale Betreiber erstellte die Anforderung in einer eigenen HSQL-Dateidatenbank über die reguläre Projekt-API. Die semantische Einbettung war abgeschaltet. Der Auftrag aktivierte Kandidatenprüfung und Teilarchitekturen für BP, IP und UA in deutscher Sprache. Pro Wurzel waren bis zu 16 Kandidaten, im ersten Abschnitt zwölf Relationsaufrufe und zwölf Quellen zugelassen.

| Beobachtung am Referenzstand A | Ergebnis |
|---|---|
| Stand des Auftrags | `PARTIAL`, Version 1, Snapshot `ee61beab-22cc-42a7-815b-09c0844fec8c` |
| Kandidaten und Aufrufe | 48 Kandidaten, zwölf verbrauchte Aufrufe, davon sechs Quellenbewertungen und sechs Navigationsbewertungen |
| Gespeicherte Architektur | Ein quellenbelegter Vorschlag `IP-1896` für den Einweisungsnachweis. Null bestätigte Beziehungen |
| Suchabdeckung | 38 Quellen ungeprüft, 35 Suchbündel unerledigt. Die native Folgeabfrage erlaubte keine automatische Budgetfortsetzung. |
| Fachlich abgenommener Entwurf | Im ersten Abschnitt nicht erreicht. Eine Dauer bis zur Abnahme liegt nicht vor. |
| Technische Dauer | 3,786 s im gespeicherten Snapshot. 7,691 s zwischen Start des Aufnahmetests und Abruf des ersten Stands einschließlich Polling. |

Die Modellantworten entstanden anhand der angebotenen C3-Knoten und des Quellenwortlauts über einen eigenen OpenAI-kompatiblen HTTP-Relay. Der hier archivierte Kontrolllauf verwendete diese Antworten erneut. Der Abgleich normalisierte bei diesem Lauf die Reihenfolge der JSON-Objektschlüssel einschließlich des eingebetteten Eingabeobjekts und der Schema-Pflichtfelder. Auftragsinhalt, Modell, Kandidaten, Rollen und Schema blieben gebunden. Der Zeitwert bezeichnet einen technischen Diagnoselauf mit 0,691 s summierter Relay-Bearbeitungszeit. Für frische Modelllaufzeiten oder den im Drehbuch spezifizierten Vergleich mit byteidentischen HTTP-Anfragen trägt dieser Zeitwert keine Aussage.

[Auftragsanfrage, nativer Snapshot, Fortsetzungsbescheid und Relay-Belege](native-reference.tar.xz) sind gemeinsam archiviert. Das Archiv enthält die zwölf gespeicherten Anfragen, Antworten, Auslieferungen und Quittungen. Die Eingangsdaten des ersten Formular-Logins und die lokale Datenbank sind davon ausgenommen.

```sh
sha256sum native-reference.tar.xz
tar -xJOf native-reference.tar.xz result/V1/1/snapshot.json | sha256sum
tar -xJOf native-reference.tar.xz result/V1/1/continuation.json
```

| Datei | SHA-256 |
|---|---|
| `native-reference.tar.xz` | `cf206dbc61e6e9f68c5bedd53d7389492b774f62ce1f7caa205cb56d8b4f61f6` |
| enthaltene `snapshot.json` | `cff5477b9a315cb35dd229ea7e81dc87b24ed961a2ea646784fc67bd2952cd4d` |

## Gepaarte Kandidatenzulassung

Ein separater Vergleich rief `CandidateAnalysisAdmission.capturePortfolio` in beiden Produktfassungen mit demselben Original, derselben eingefrorenen Modellbindung und denselben mitgelieferten Bytes für Arbeitsmappe, Overlay und Beziehungen auf. Die Ports für Katalogjournal und Modellbindung lieferten diese Testeingaben. Der A-Aufruf reproduzierte die ursprünglich persistierten 48 Kennungen in ihrer Reihenfolge und sämtliche Beleg- und Fokusangaben. Die Vergleichsfixture stammt aus einer vorherigen separaten Aufnahme desselben Falls und hat eine eigene unveränderliche Katalogrevisions-ID.

A und B lieferten in diesem Test semantisch denselben Plan. Nur die Kennung der Mustersammlung wechselte. Beim Muster `EVIDENCE_ASSIGNMENT` waren Nachweis und Abruf belegt. Die Zuordnung zu einem konkreten Vorgang fehlte. Das Muster blieb in beiden Fassungen unvollständig und steuerte keine Kandidaten oder Kanten bei. Die [maschinenlesbare Gegenüberstellung](admission-comparison.json) enthält die 48 Kennungen, Quellspannen und Eingabefingerabdrücke.

## Ein begrenzter Relationsdurchlauf am eingefrorenen Kandidaten B

Der normale B-Webserverstart wurde in dieser Testumgebung mehrfach vor der Auftragserfassung per SIGKILL beendet. Sein Ersatz für diesen Teilversuch öffnete die drei Original-Katalogbereiche im regulären `AdmittedCatalogue`, verwendete `RequirementRelationSearch.searchCandidates`, die produktive Prompt- und Schemaerzeugung und den normalen `OpenAiCompatibleGateway`. Der Projekt- und HTTP-Wrapper wurde dabei ausgelassen. Ein eigens gestarteter Antwortgeber ohne Zugang zum Bewertungsbogen beurteilte jeden eingehenden Request frisch. Die Nutzlasten, ihre Antworten, die Auslieferungsquittungen, der vollständige Relationsbericht und der ausgeführte Java-Aufrufadapter stehen im [Archiv des B-Abschnitts](candidate-relation-slice.tar.xz). Seine SHA-256-Prüfsumme ist `4ee54a3683b2dbc0f939d75c818e241df331d4ced8c1e24ad9aa37264706762c`.

Vom identischen Bestand der 48 Kandidaten erreichten neun die Quellenprüfung. Die sechs Quellaufrufe wurden vollständig beantwortet, neun Vorschläge verworfen und 39 Quellen verblieben ungeprüft. Bei verfügbaren Zielpfaden sieht die Produktionsregel `sourceCallAllowance` von zwölf möglichen Aufrufen sechs für die Quellen vor. Mangels bejahter Beiträge bestand kein Auftrag zur Navigation oder Verifikation eines Zieles. Der Bericht hielt `SOURCE_LIMIT`, 78 ausstehende Quellen-/Zielsuchen und null bestätigte Kanten fest. Das Zeitfenster der Suche betrug 53,575 s einschließlich 53,131 s summierter Relay-Zeit.

Die Quellbündel unterscheiden sich vom regulären A-Weblauf. Beispielsweise war `IP-1896` im ersten B-Abschnitt noch nicht an den Antwortgeber gelangt. Die Beobachtung erklärt weder eine Verschlechterung des Musters noch eine Beschleunigung. Für die Kernaufnahme existiert kein Portfolio-Auftragsdatensatz mit serverseitig freigegebener Fortsetzungs-ID. Die reguläre Weiterführung eines gespeicherten Portfolio-Auftrags erfordert den im Drehbuch beschriebenen positiven Fortsetzungsentscheid. Im A-Auftrag blieb diese Freigabe gesperrt.

## Erneuter nativer Abruf von A nach der Provenienzkorrektur

Eine Kopie der gespeicherten A-Projektdatenbank wurde mit den A-Renderern und ausschließlich der korrigierten Klasse `SnapshotWordReportService` gestartet. Die reguläre HTTP-API lieferte alle sieben Dateien für denselben Snapshot erfolgreich mit Status 200 aus. Sie sind mit Anforderung und Export-Fingerabdrücken im [nativen Empfängerarchiv](native-a-exports.tar.xz) erhalten. Dessen SHA-256-Prüfsumme ist `3a3341301fae41dbca7070fef4bd1d143df31b3c50727c27c0116899a9a73b6d`.

| Dokumentzweck | Erhaltene Artefakte |
|---|---|
| Entscheidung und fachliche Belege | Entscheidungsbericht als JSON, HTML und DOCX |
| Architekturansicht | Eigenständiges Architektur-DOCX und Architektur-PDF |
| Austausch | ArchiMate-Paket und Visio-Paket, jeweils als eigenes ZIP |

Eine künftige Version der Budgetregel könnte eine ungenutzte Navigationsreserve schrittweise für weitere Quellen freigeben, solange noch ungeprüfte Quellen und ein Mindestbudget für die unabhängige Gegenprüfung existieren. Die heutige Regel ist Teil der gespeicherten Wiederaufnahmestrategie. Für einen Vergleich wären eine neue Regelversion, derselbe Fall mit identischem Gesamtbudget sowie die Zahl abgeschlossener Pflichtpfade und der Aufwand für unveränderte Fortsetzungen erforderlich.

## Derselbe gespeicherte A-Snapshot mit sämtlichen Änderungen

Eine weitere isolierte Kopie der Projektdatenbank verwendete die neuen deutschen Berichtstexte und Renderer, die Erkennung der nachgestellten offenen Methodenfrage und die Provenienzkorrektur. Der authentifizierte Abruf lieferte den [Entscheidungsbericht als JSON und HTML mit HTTP-Belegen](native-final-exports.tar.xz). Beide Antworten tragen die ursprüngliche Snapshot-ID. Gegenüber den A-Renderern stimmen die HTTP-Werte für `X-Taxonomy-Data-SHA256` und `X-Taxonomy-Graph-SHA256` überein. Der gemeldete Wert für `X-Taxonomy-Analysis-SHA256` wechselt von `bfa3f902…` auf `c78ec31e…`. Die vollständigen Werte stehen in den beiden HTTP-Belegen. Das Archiv hat die SHA-256-Prüfsumme `b3234cf7e8ce170478a198b2fd11c79a5b9c8b26bb31bf478891203e0cb94049`.

Im A-JSON war das Register der offenen Quellenentscheidungen leer. Das abschließende Register enthält genau den Wortlaut „Wie der Abholschein übermittelt wird, bleibt offen.“ bei UTF-16-Positionen `[478, 529)`. Das HTML wiederholt diesen Satz unter „Offene Entscheidungen im Originaltext“. Der Originaltext war bereits im A-Bericht erhalten. Der gespeicherte Graph umfasst weiterhin ein Element und null Kanten. Beim anschließenden Word-Abruf brach die Verbindung ohne HTTP-Antwort ab. In diesem Lauf wurden die weiteren vier Formate nicht abgerufen. Die beiliegende finale Word-Datei aus dem Produktionsrenderer und die sieben nativen Dateien mit A-Renderern sind im [visuellen Prüfprotokoll](README.md) gesondert beschrieben.

Ein letzter separater Versuch startete die finale Produktfassung ausschließlich für eine frische native Portfolioanalyse. Der vorbereitete Aufruf hätte nach der Anmeldung denselben Auftrag mit eigenem Antwortgeber eingestellt und bei einer positiven Fortsetzungsauskunft genau einen weiteren Abschnitt abgerufen. Die Server-JVM wurde nach dem Laden der Promptvorlagen während des Systemstarts per SIGKILL beendet. Der Beobachter erfasste 56 Speicherproben und einen Spitzenwert von 472.716 KiB. Die Ursache des Signals ist nicht belegt. Es entstanden null Provider-Anfragen, null neue Snapshots und keine verwertbare Zeit bis zum Ergebnis. Damit bleibt der separate B-Relationsdurchlauf der vorliegende frische Test der Kernanalyse für diesen Fall.
