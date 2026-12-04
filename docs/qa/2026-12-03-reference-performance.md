# Finaler Referenzdurchlauf vom 3. Dezember 2026 mit Abnahmegrenzen

**Drei von drei Fällen durchliefen V1, S1, V2 und S2. Für keinen Fall ist die fachliche Gleichwertigkeit belegt.** Alle sieben Hauptlauf-Snapshots einschließlich der ausdrücklich ausgelösten EA-Fortsetzung sind `PARTIAL`. Die unabhängige Prüfung fand in keinem Stand einen vollständig belegten Pflichtpfad. 77 angebotene Exportanhänge wurden gespeichert und strukturell geprüft. Das abgeschlossene Cold-Backup ließ sich in einer getrennten Instanz wiederherstellen. Zwei gezielte Backend-Optimierungen senkten die gemessenen Komponentenkosten. Für die authentifizierte HTTP-Vorschau sank der Median im kontrollierten Paarvergleich um 55,6–57,4 %. Der Lauf belegt weder eine Beschleunigung einer vollständigen Analyse noch des Architekturrenderers. Die A–J-Matrix unten weist die Grenzen der Abnahme aus. [Referenzdrehbuch](../testing/reference-architecture-playbook.md)

## Bindung und Messumgebung

Der unveränderte Ausgangsbuild stammt von `03d626544cdcaa85f3c7da8d1d90af32e3babaf3`, Tree `2df0e509fc536892a2231f5c62eed5a2fc2ba925`. SHA-256 des gestarteten Anwendungspakets: `ca1b6b375c7b215a3d5e5b3efac1235ff8a1fb294d2f63d3c553cebc8d9a74c3`. Die lokalen Implementierungscommits sind `b28ab0500b` und `8cfdce917b9fbe7a5a08a93196793d33251cfb5e`.

| Paket | Git-Commit / Tree | SHA-256 der gestarteten Anwendung |
| --- | --- | --- |
| Kombinierte Backend-Optimierungen, kontrollierter HTTP-Vergleich und Fehlerfälle | `fd9c75b498fca01fdafd7e13044fe1b8c97ee4b3` | `4be09f192befa29075368d92b02577320551ec3d5a0f7d42023a7920d092ce2c` |
| Zusätzlich korrigierte Oberfläche | `e878e280f5f64d7d7c1cda527c912f1fbeaf2bb3`, Tree `1be10ca8170678b4576bc5a28badb961abd2337f` | `e189bd00377073c465ea0cc431588fa1092ae00ca764671ed6526c225098499b` |

Die optimierten Pakete wurden aus normalen, sauberen Git-Klonen gebaut; die eingebettete Commitkennung und `git.dirty=false` sind geprüft. Der lange A–G-Referenzlauf lief auf dem Ausgangspaket, auch nach seinem Neustart. Damit werden alte Ergebnisse nicht nachträglich einem neuen Build zugeschrieben. Vollständige Modul-/Providerbindungen liegen in den Laufmanifesten.

Java: Temurin 25.0.5+8. Maven Wrapper: 3.10.2. Anwendung: Spring Boot 4.2.0, HSQLDB-Dateiprofil, 2 GiB maximaler Heap, vier aktive Prozessoren. Der produktive Katalog enthält 2.572 Einträge aus acht Blättern; Embeddings sind abgeschaltet. STANDARD-Profil, höchstens 50 Architekturelemente, ein Verifikationsdurchlauf. Relationsbudget: 64 neue Calls je Abschnitt, 128 insgesamt, keine automatische Fortsetzung. Ein normaler Portfolio-Worker bearbeitet Analysen und Überarbeitungen nacheinander.

Die echten Anwendungsprompts gehen über den Assistant Completion Relay an isolierte Antwortgeber. Eingesetzt ist `gpt-6.2-sol` mit hoher Reasoning-Einstellung; die in der Anwendung protokollierte Transportkennung lautet `assistant-relay-20261203`. Originaltext und Prüforacle bleiben getrennt. Mock, Replay und lokal vorgefertigte Modellantworten werden nicht benutzt. Nach dem dritten Laufzeitverlust wurden ab 20:35 MEZ getrennte Antwortgeber für Hauptlauf und Edge-Fälle eingesetzt; diese geänderte Zuteilung und jeder Workerwechsel sind in der Provenienz vermerkt. Dieser Lauf ist **kein vLLM- oder Inferenzbenchmark**. Rohzeiten, Prompt-/Antwort-Hashes und ausgelieferte Relay-Belege bleiben erhalten.

Firefox 159 läuft über Playwright 1.65.1. Chromium konnte wegen eines gesperrten AF_UNIX-Socketaufrufs nicht starten. Diese Umgebungsgrenze ist kein Anwendungsfehler und kein bestandener Chromium-Test. JavaScript-Verträge laufen über Maven.

## Komponentenoptimierungen

### Gespeicherte Katalogbytes

`CatalogueSourceJournal` erzeugte für bereits vorhandene Datenbankbytes erneut einen wachsenden Stream-Puffer. Der neue interne `CatalogueSourceBytes.copyOf`-Pfad prüft die 64-MiB-Grenze vor dem Kopieren, übernimmt eine eigene Kopie und berechnet deren SHA-256. Referenz-, Längen- und Hashprüfungen bleiben bei jedem Lesezugriff erhalten. Stream-Verhalten, Parser- und Speicherkopien, Unterbrechungen und bereinigte Fehlermeldungen bleiben geschützt. Eine neue Integrationstestfolge weist nach, dass gleichlange Datenbankkorruption auch nach einem erfolgreichen ersten Lesezugriff abgelehnt wird.

Gemessen wurde die tatsächliche Klasse mit dem vollständigen zweisprachigen Arbeitsbuch (1.114.213 Bytes), dessen SHA-256 `000b695bcd09a2ec7aff889cf62b2f83929861a3f147eaa3c2b60e2bf77b7f9d` in allen 840 Aufnahmen einschließlich Warmup übereinstimmte. Drei eigenständige JVMs, je 40 Warmup-Paare und 100 alternierende Messpaare, 256 MiB Heap. Keine Zeitassertionen. JaCoCo war nur für die Messung abgeschaltet.

| Messung | Bisheriger Stream-Pfad | Direkte defensive Kopie |
| --- | ---: | ---: |
| Median allokierter Bytes | 5.309.400 | 1.114.832 |
| Gepoolter Median, 300 Paare | 1,243 ms | 0,867 ms |
| Fork-Mediane | 1,167 / 1,186 / 1,312 ms | 0,839 / 0,860 / 0,913 ms |

Das entspricht 79,0 % weniger Allokation und 30,3 % weniger Zeit innerhalb dieser Komponente. JDBC, Parser, HTTP, Browser und Modellaufrufe liegen außerhalb des Messintervalls. Rohdatei `retained-component/final-samples.csv`, SHA-256 `cf4361be66fa28804469d64a432b2add1bbb4c02b905a160cb1a14cc56a26708`.

### Quellstand ohne unbenutzte Git-Versionsliste

Die Analysezulassung benötigt den ausgewählten Architekturquellstand, verwendete dafür jedoch den vollständigen Editor-Leseweg einschließlich Git-Historie. `ArchitectureEditorService.readSource` teilt jetzt dieselbe Auswahl- und Prüfungslogik und lässt ausschließlich die Ermittlung von `Document.versions` aus. Normales Editorlesen, Workspace-Operationshistorie, Autorisierung, Erreichbarkeit und historische Checkpoints bleiben erhalten.

Der Servicevergleich umfasst 540 alternierende Messpaare in drei JVMs und Historien mit 1, 100 und 1.000 Commits. In jedem Paar stimmen der ausgewählte Head, DSL, Kontext, Zustand und alle übrigen Dokumentfelder überein. Verwendet wurde ein expliziter erreichbarer Checkpoint mit In-Memory-JGit; das ist kein HTTP- oder Datenbank-Lasttest.

| Historie | Bisheriger Service, Fork-Mediane | Quellstandlesen, Fork-Mediane |
| --- | ---: | ---: |
| 1 Commit | 0,253–0,278 ms | 0,143–0,156 ms |
| 100 Commits | 0,891–1,065 ms | 0,042–0,058 ms |
| 1.000 Commits | 14,308–17,004 ms | 0,062–0,085 ms |

Bei 1.000 Commits sinkt die mediane Allokation von 3.645.128 auf 32.952 Bytes. Rohdatei `performance-probes/source-read/samples.csv`, SHA-256 `961eb181cfea6a3af6927a7644ed0eba8d111c937789292f690164add6e353f0`.

## Kontrollierter Vergleich der HTTP-Vorschau

Für den Paarvergleich wurden zwei frische JVMs mit denselben bytegleichen, bei gestoppter Anwendung kopierten Daten gestartet: je 1.536 MiB Heap und vier aktive Prozessoren. Je Fall und Laufzeit gingen 100 Warmup-Aufrufe voraus, gefolgt von 60 Messpaaren. Die Reihenfolge innerhalb eines Paars alternierte; auch die Fallreihenfolge rotierte. Gemessen wurde der authentifizierte native `POST /api/analysis/preview` bis einschließlich vollständiger JSON-Decodierung und Schreiben des Messbelegs. Es gab keine Modellaufrufe. Alle 480 Antwortpaare einschließlich Warmup, insgesamt 960 Antworten, waren im vollständigen JSON-Inhalt identisch.

| Fall | Median Ausgangspaket | Median optimiert | p95 Ausgangspaket | p95 optimiert | Beobachtete Medianänderung |
| --- | ---: | ---: | ---: | ---: | ---: |
| WQW-001 | 32,977 ms | 14,113 ms | 44,291 ms | 18,667 ms | −57,2 % |
| DR-001 | 31,454 ms | 13,387 ms | 46,565 ms | 20,994 ms | −57,4 % |
| EA-001 | 29,572 ms | 13,127 ms | 49,176 ms | 19,169 ms | −55,6 % |

Das ist **ein Paar frischer JVMs, kein stationärer Last- oder Kapazitätsnachweis**. Trotz gleichen Warmups wurde das Ausgangspaket innerhalb des Messfensters noch schneller: beispielsweise WQW-Median 39,720 ms in der ersten und 27,374 ms in der zweiten Hälfte. Die Optimierung lag dabei bei 14,586 bzw. 13,096 ms. Frühere Messfenster mit unterschiedlich alten JVMs ergaben auch umgekehrte Rangfolgen; sie bleiben erhalten und werden nicht als kausaler Vergleich verwendet. Rohdatei `performance-probes/paired-http/results.json`, SHA-256 `b35b19677a3a5434344680622254d6e79a9096fa9c13fb31fb9ce48c63ce458b`.

Der Browservergleich misst echte Eingabe, HTTP-Antwort, bedienbaren Vorschauzustand und zwei Animationsframes. Nach je zwei Warmups folgten je fünf Messungen. Am Desktop lagen die Fallmediane zuvor bei 150,55–166,48 ms und danach bei 141,43–163,96 ms; mobil bei 164,05–166,78 bzw. 149,94–157,98 ms. Die vorhandene Eingabedrosselung dominiert diesen Umfang. Daraus folgt **keine durchgehend nachgewiesene Beschleunigung der Browseroberfläche oder der vollständigen Analyse**.

## Eng begrenzte Oberflächenkorrekturen

Ein echter kooperativer Zeitstopp während der Katalogbewertung erzeugte einen lesbaren `PARTIAL`-Snapshot, bevor ein `relationSearchReport` existierte. Der Grund lag ausschließlich in der englischen Rohdiagnose `summary.errorMessage`. Die bisherige lokale Erklärung griff nur für einen Relationsbericht. Die korrigierte Ansicht erklärt den beendeten Lauf, das gespeicherte unvollständige Ergebnis und noch zu prüfende Arbeit jetzt auch in diesem frühen Zustand auf Deutsch und Englisch. Sie setzt sowohl `PARTIAL` als auch den ausdrücklichen `TIME_LIMIT`-Präfix voraus, vermeidet eine doppelte Meldung bei vorhandenem Relationsgrund und erhält die Rohdiagnose unverändert. Sie verspricht keine ungeprüfte Fortsetzung.

Zwei weitere native Beobachtungen betrafen die Lesbarkeit: Inaktive Detailreiter hatten einen gemessenen Kontrast von 4,254:1. Sie verwenden nun die vorhandene Bootstrap-Farbe für hervorgehobenen Primärtext, ohne aktive oder deaktivierte Reiter umzudefinieren. Ein langer Snapshot-Bezeichner verursachte bei 320 CSS-Pixeln 3,017 Pixel Seitenüberlauf; das Flexkind darf nun schrumpfen und seinen Bezeichner umbrechen.

Die abschließende Live-Wiederholung am korrigierten Paket bestand alle 18 Kombinationen aus Deutsch/Englisch, 1.280/390/320 CSS-Pixeln und Öffnung/Reload/Direktlink. Die begrenzte Probe dauerte 30,030 Sekunden, meldete keine Page- oder HTTP-Fehler und erzeugte null Modellanfragen. Die lokale Erklärung und die Rohdiagnose blieben erhalten. Die Seitenbreite entsprach jeweils exakt der Viewportbreite; der gemessene minimale Reiterkontrast betrug nach Komposition der Hintergrundfarben 12,768:1. Die zusätzliche Prüfkopie lief mit 768 MiB Heap und zwei aktiven Prozessoren und wurde unmittelbar danach geordnet gestoppt; daraus wird keine Performanceaussage über andere Laufzeitbudgets abgeleitet.

Frühere Versuche hatten zunächst 14 erfolgreiche Kombinationen, daneben Browser-Wartefehler während starker systemweiter Verzögerungen und später schon beim Login. Diese Fehlversuche bleiben mit Screenshots und Originaldiagnose erhalten. Die Wiederholung wartet ausdrücklich auf DOM-Bereitschaft und den tatsächlich ausgewählten Snapshot. Die gespeicherte TIME_LIMIT-Quelle wurde aus einem zuvor nativ verifizierten Cold-Archiv in ein neues privates Datenverzeichnis übernommen; sämtliche 25 Dateihashes stimmten überein, und es wurden keine Analyseergebnisse injiziert. Vollständige Belege: `reference-ui-focused/evidence/time-limit/browser-final-recheck/observations.json` und `control/results/004-final-bounded-browser-recheck.json`.

## Bereits ausgeführte Prüfungen

| Maven-Lauf | Umfang | Ergebnis |
| --- | --- | --- |
| Ungefiltertes Knowledge-Modul mit Abhängigkeiten | 4.382 Tests, darunter 1.026 Knowledge und 1.724 Workspace | keine Fehler oder übersprungenen Tests |
| Abschließende Katalog-Regressionen | 35 Knowledge, 8 Preview-Verträge, 11 Journal-Integrationen; zusätzlich drei Messforks | keine Fehler oder übersprungenen Tests |
| Quellstand und direkte Admission-Verbraucher | 51 Workspace, 27 Analysis-API, 29 App-Tests | 107 erfolgreich |
| Ergänzende Drehbuch-Regressionen | 4.100 JavaScript-Verträge und 128 Tests für Fristen, Wiederaufnahme, Call-Ledger, Root-Navigation und Klärungszuständigkeit | 4.228 erfolgreich |
| TIME_LIMIT-/UI-Korrektur mit Wiederaufnahmeverträgen | 266 Tests; neue Meldungsfälle zuvor gezielt rot | keine Fehler oder übersprungenen Tests |
| Abschließende fokussierte UI-Verträge | 50 Tests, darunter echter `SUCCESS`-Status ohne falsche Zeitgrenzenmeldung und erhaltene Rohdiagnose | 50 erfolgreich |

Die Zahlen beschreiben einzelne Läufe mit teilweise überlappenden Testmengen. Sie sind nicht zu einer Anzahl unterschiedlicher Tests zu addieren. Paketierung erfolgt separat mit ausdrücklich übersprungenen Tests; deren Erfolg wird nicht als zusätzlicher Testlauf gewertet.

Die GitHub-Prüfungen von PR #1643 für den Code-Stand `e878e280f5f64d7d7c1cda527c912f1fbeaf2bb3` sind abgeschlossen: CI/CD, Scenario Architecture Acceptance, Database Compatibility, Reformulation Usage, Kubernetes Constrained Smoke, JGit Storage Consumer Contract, Document Template Report E2E, Documentation Screenshots und Security Scan erfolgreich. CodeQL wurde gemäß Workflow-Politik übersprungen. GitHub verzeichnet den Merge durch `carstenartur` um 20:33:24 UTC als `f11173bb2856c6305d6c75cb52dc95ed7cc0ec5a`. Der Merge besitzt denselben Tree `1be10ca8170678b4576bc5a28badb961abd2337f` wie der geprüfte Code. Dieser abschließende Bericht gehört zur Dokumentationsfolge und hat einen eigenen Prüfstand. [Code-PR #1643](https://github.com/carstenartur/Taxonomy/pull/1643)

### Maven-Aufrufe für die Reproduktion

Die folgenden Aufrufe lassen sich aus dem Wurzelverzeichnis eines sauberen Checkouts des geprüften Codes mit Temurin 25 und dem Repository-Wrapper ausführen. Die protokollierten Läufe nutzten `-o` mit bereits bereitgestellten Maven- und Frontend-Abhängigkeiten. Für eine frische Umgebung müssen diese zuerst verfügbar sein. Die Task-Berichte und Maven-Logs liegen im Evidenzpaket.

**Katalog und Journal (Task 1).** Der Repository-Buildcache war eingeschaltet. Die ungefilterte Prüfung verwendete die Phase `package`, die Anwendungsprüfung mit Failsafe die Phase `verify`.

```sh
./mvnw -o -B -ntp -pl taxonomy-knowledge -am package
./mvnw -o -B -ntp -pl taxonomy-knowledge -am test \
  -Dtest=CatalogueSourceBytesTest,CatalogueSnapshotServiceTest,CataloguePreviewRelationIndexTest \
  -Dsurefire.failIfNoSpecifiedTests=false
./mvnw -o -B -ntp -pl taxonomy-app -am verify \
  -Dtest=CatalogueAnalysisPreviewControllerTest -Dit.test=CatalogueSourceJournalIT \
  -DskipITs=false -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false
```

**Quellstandlesen und Admission (Task 3).** Für diese Läufe galt `MAVEN_OPTS='-Xmx1024m -XX:ActiveProcessorCount=4'`. Der Workspace-Lauf nutzte den regulären Cache. Im App-Reaktor war er nach einer Abhängigkeitsauflösungsstörung ausdrücklich deaktiviert.

```sh
export MAVEN_OPTS='-Xmx1024m -XX:ActiveProcessorCount=4'
./mvnw -o -B -ntp -pl taxonomy-workspace -am test \
  -Dtest=ArchitectureEditorServiceTest -Dsurefire.failIfNoSpecifiedTests=false
./mvnw -o -B -ntp -Dmaven.build.cache.enabled=false -pl taxonomy-app -am test \
  -Dtest=ArchitectureEditorServiceTest,SelectedArchitectureAdmissionModelTest,AnalysisResponsibilityLookupTest,CivilApplicationProcessProjectionTest,CatalogueAnalysisPreviewControllerTest,AnalysisApiControllerTest,PreparedRelationTransportSchemaTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

Die Messklassen für den Drei-Fork-Katalogvergleich und das JGit-Messprogramm sind separate Fixtures im Evidenzpaket. Die oben aufgeführten Regressionen funktionieren ohne sie. Für die Messwerte sind `retained-component/`, `performance-probes/source-read/` sowie `task-1-report.md` und `task-3-report.md` im Kampagnen-Ledger maßgeblich. Die dort gemeinsam mit den drei Messforks ausgeführten schmalen Task-1-Regressionen liefen mit deaktiviertem JaCoCo und aktiviertem Maven-Buildcache.

### Öffentliches Prüfpaket

Das [Prüfpaket zum Referenzlauf](https://github.com/user-attachments/files/35881822/Taxonomy_Reference_Performance_Review_2026-12-03.zip) enthält 164 bytegetreue Originaldateien. Dazu gehören die Fixtures und Messproben der Komponentenvergleiche, sieben native Graphberichte und alle 30 Paare der ursprünglichen und wiederhergestellten GET-Antworten. Das ZIP umfasst 1.442.701 Bytes. Seine SHA-256-Prüfsumme lautet `527cf7608d74eb7335e75f6d3b997b0a058dfb7f9dc2d07029dcd05915a02de4`.

Nach dem Entpacken lässt sich die Integrität mit Python ab 3.9 offline prüfen.

```sh
python3 verify_evidence.py \
  --expected-manifest-sha256 398f075fd0df15326e64ab40c1e07aa1967389c4ddc3eb3e0503d8e241f3afe9
```

Das Manifest bindet die Originaldateien und den Prüfer. Dieser vergleicht unter anderem die 14 Graphhashes und die 30 vollständigen Antwortpaare. Die HTTP-Vorschauproben enthalten die Messzeiten und Antwortdigests. Die vollständigen HTTP-Vorschauantworten, Datenbanksicherungen und privaten visuellen und fachlichen Prüfunterlagen verbleiben außerhalb des öffentlichen Pakets.

## Native Referenzfälle und Laufzeiten

Die drei ursprünglichen UTF-8-Anforderungen wurden am 3. Dezember 2026 ab 18:47:47 MEZ unverändert als V1 angelegt. Die fortlaufende Wandzeit beginnt dort; Warteschlangen, Unterbrechungen, Überarbeitung und spätere Browseröffnung werden nicht aus ihr herausgerechnet. Alle nachfolgenden technischen Zeitstempel in Rohdateien sind UTC.

| S1 | Gespeicherter Snapshot | Knoten / modellgeprüfte Beziehungsvorschläge | Bewertet / unbekannt, von 2.572 Katalogeinträgen |
| --- | --- | ---: | ---: |
| WQW-001 | `41428e5f-4332-4905-952c-951dbb6af9f6` | 13 / 3 | 116 / 2.456 |
| DR-001 | `4293a412-6d02-4312-b8c4-3470e5b981a9` | 16 / 4 | 175 / 2.397 |
| EA-001 | `1a464fd2-453e-4127-8171-67f31a29e8aa` | 34 / 2 | 246 / 2.326 |

Alle drei S1 sind nativ `PARTIAL`. Je 64 tatsächliche Relationscalls wurden verbraucht. Die Relationsberichte melden `PAUSED`, aber einen leeren globalen `stopReason`; daraus wird kein `TIME_LIMIT` abgeleitet. Offene Suchaufgaben bleiben erhalten: WQW 71 ausstehend/10 ungeklärt, DR 194/23, EA 353/16. EA weist zusätzlich 7 noch nicht bewertete von 57 Relationsquellen aus. Eine größere Knotenzahl ist kein Nachweis vollständiger gerichteter Funktionspfade.

Die Beziehungen bleiben im gespeicherten Entwurf `PROPOSED`. Die separate Modellprüfung ist keine fachliche Freigabe durch einen Menschen und kein Nachweis eines tatsächlich funktionierenden Betriebssystems.

| S1, jeweils ein Lauf | Wartezeit vor Worker | Aktives Worker-Fenster | Vereinigung der Relay-Warteintervalle | Rest im Worker-Fenster | Relay-Antworten |
| --- | ---: | ---: | ---: | ---: | ---: |
| WQW | separat im Ereignisprotokoll | 794,786 s | 786,281 s | 8,505 s | 89 |
| DR | 793,077 s | 935,110 s | 927,743 s | 7,367 s | 101 |
| EA | 1.726,261 s | 1.285,606 s | 1.277,997 s | 7,609 s | 110 |

Der Rest ist weder CPU- noch Inferenzzeit. Die Relay-Zeit umfasst auch Bereitstellung, Dispatch und Bearbeitung des isolierten Antwortgebers. Aus diesen Einzellaufzeiten wird keine p95 gebildet. Die serverseitige Snapshotdauer hat eine engere interne Grenze und wird deshalb nicht mit dem vollständigen Worker-Fenster gleichgesetzt. Der Copilot beendete bei EA zwischenzeitlich das Warten nach seiner eigenen Frist; der Analyseworker lief weiter und speicherte S1. Eine spätere reine Statusabfrage zeigte denselben Vorgang mit ausgewähltem Ergebnis, ohne erneuten Analyse- oder Resume-POST.

WQW und DR besaßen keine fachlichen Autorenfragen im S1; der native Klärungsaufruf wurde jeweils mit HTTP 409 abgelehnt. Das ist die vorgesehene Trennung offener Architekturarbeit von Autorenfragen. EA lieferte fünf offene Autorenfragen. Die Überarbeitung bewahrt unbeantwortete Fristen, Berechtigungen und externe Festlegungen als offen.

WQW: Die erste Vorschau wurde am 3. Dezember um 19:59:31 MEZ abgelehnt; ein anschließender GET belegte unveränderte V1 und keinen Übernahme-POST. Nach erneuter Prüfung wurde am selben Tag um 20:00:03 MEZ V2 bestätigt: Datenbank-ID 4, Versionsnummer 2, Text-SHA-256 `8b5bde3c3fc30b6984fd4cd769023a00760e0048a2559b53880c50e31ec66027`. Der Zieltext enthält den vollständigen Originaltext und sechs ausdrücklich offene Fragen, keine neuen verbindlichen Zahlen oder Produkte. Die Übernahmequittung `8e1f7b05-b0c0-441c-a7ed-d02982f9f384` benennt Quelle, Zielversion, Akteur und Zeitpunkt. Der S2-Auftrag bindet exakt V2; S1 blieb beim erneuten historischen Abruf bytegleich.

DR: Derselbe Überarbeitungslauf überstand zwei Unterbrechungen und schloss mit 52 gespeicherten Teilschritten ab. Nach verworfener erster und ausdrücklich bestätigter zweiter Vorschau entstand am 3. Dezember um 20:20:39 MEZ V2, Datenbank-ID 5, Text-SHA-256 `c189d67ece9a8e84b6133af69e596e61a4d74e0ee655bdce1ed2f4b556b5c3d4`. Der vollständige Originaltext und sechs offene Fragen bleiben erhalten, einschließlich der unveränderten Vier-/24-Stunden-Ziele. Quittung: `cfbbd628-3589-4805-abcc-b3367fb9054f`.

EA: Die automatische Synthese endete im vorhandenen Lauf `961f0524-9f5c-4e8e-9290-cf49b529acc1` mit `INPUT_TOO_LARGE_FOR_PROVIDER`. Alle 34 NODE-Teilantworten blieben erhalten; keine erfolgreiche Zusammenführungsrevision wurde behauptet. Der Code prüft unteilbare Detaildatensätze und die Grenze von 16 Detailansichten vor dem Provideraufruf. Welche dieser beiden Prüfungen in diesem Lauf genau auslöste, ist nicht belegt. Statt einer stillen Kürzung wurde eine ausdrücklich als `HUMAN_DECISION` gekennzeichnete manuelle Revision gespeichert: vollständiger Originaltext plus vier unterschiedliche, wörtlich erhaltene Autorenfragen. Alle fünf ursprünglichen Frage-IDs blieben offen, auch die zwei IDs mit gleichem Wortlaut. Die sichtbaren Warnungen `NOT_SYNTHESIZED`, `UNRESOLVED_QUESTIONS`, `REVIEW_PENDING_EDITS_AND_DECISIONS` und `ADDITIONS_REQUIRE_REVIEW` wurden geprüft und bestätigt.

Die EA-Übernahme wurde tatsächlich im Browser durchgeführt: erste Vorschau schließen, unveränderte V1 nativ nachlesen, zweite Vorschau öffnen und genau einmal bestätigen. Der Dialog beschriftete Quell- und aktive Version mit der fachlichen Nummer 1, obwohl die Datenbank-ID 3 lautet. Um 20:38:56 MEZ entstand V2, Datenbank-ID 6, Text-SHA-256 `e9b81641b63dd4d1832fae6174b3821d3e34dd4a91539d025b264d537e346897`, Quittung `d565809c-85c6-467d-a5ea-bb9783023ff0`. Browser, anschließend reine native Versions-/Quittungsabfragen und das gespeicherte S1 belegen dieselbe Herkunft. Die Browserprobe dauerte 8,005 Sekunden ohne Page-/HTTP-Fehler. Der Versionswechsel während der Aktualisierung wurde anschließend auf einer getrennten Wiederherstellungskopie geprüft.

**Konkurrenzprobe zur Übernahme auf der EA-Kopie.** Versuch 004 lief am 3. Dezember um 20:54:00,518 UTC nach 11,007 Sekunden mit Exitcode 0 aus. Der Browser schickte genau einen Übernahme-POST. Die echte native Antwort mit Zielversion 2 (ID 6) wurde im Transport zurückgehalten. Währenddessen wurde durch genau einen Versions-POST V3 (ID 7) gespeichert und aktiv. Nach unveränderter Zustellung der Antwort nannten Dialogbestätigung, Hauptstatus `#reformulationStatus` und Übernahmeverlauf weiterhin Zielversion 2. Der Beleg beruht auf DOM-Prüfungen der drei Texte. Die langen Dialogbereiche lagen in den zunächst aufgenommenen Screenshots teilweise außerhalb des sichtbaren Ausschnitts. Quelltext V1 und bestätigter Text V2 blieben unverändert, Konsolen- und HTTP-Fehlerlisten waren leer und der Modellanfragezähler blieb bei null.

Versuch 002 scheiterte im Harness vor einem POST. Versuch 003 endete im Harness-Timeout nach gespeicherter V2-Übernahmequittung, ohne V3. Die lesende Diagnose 201 und beide Fehlversuche sind erhalten. Erst Versuch 004 wies die vollständige Konkurrenzsequenz nach. Er fand zwei vorhandene Quittungen vor und fügte genau eine weitere hinzu. Hauptlauf und vorher erstellte Cold-Sicherung enthalten diese Änderungen der Kopie nicht. Nachweise unter `reference-baseline-restored-final/control/results/004-real-concurrent-v3-adoption-final.json` und `reference-baseline-restored-final/evidence/EA-001-concurrent-adoption-final/attempt.json`.

### Zweiter Analysezyklus

DR-S2 `feaa937d-dbf1-46b3-9bf3-87dcddf76b34` wurde um 20:28:57 MEZ, vor dem dritten Laufzeitverlust, nativ als `PARTIAL` gespeichert. Der konkrete Stoppgrund lautet `MEMORY_PRESSURE: analysis stopped before starting further work; completed results are retained.` Es bleiben vier Prozessknoten, keine Beziehungen und 33 bewertete/2.539 unbekannte Katalogeinträge. Das Journal weist sieben abgeschlossene von sieben versuchten Modellaufrufen aus. Warteschlange: 371,405 Sekunden; Worker-Fenster: 112,367 Sekunden; engere Snapshotdauer: 111,900 Sekunden. Für diesen Lauf wird keine von überlappenden Modell-/Überarbeitungsarbeiten getrennte Relay-Zeit behauptet.

Der Speicherschutz misst den JVM-Heap. Ein genauer Heapwert im Moment dieses Stopps ist nicht erhalten; ein Speicherleck, Host-OOM oder bestimmter Auslöser ist damit nicht nachgewiesen. Native reine GET-Prüfungen zeigen: Eintragswiederherstellung ist wegen des vorhandenen Snapshots nicht verfügbar; Budgetfortsetzung dieses Snapshots ist wegen der anderen Teilursache ebenfalls nicht verfügbar. Es wurde keine neue Vollanalyse erzwungen und keine Fortsetzung vorgetäuscht. Der erhaltene Teilstand und beide Begründungen stehen in der Evidenz.

EA-S2 `69d1668d-989d-4e91-87ef-6ba063eaae3a` wurde um 21:05:14,996 MEZ als `PARTIAL` zu V2 ID 6 gespeichert: 23 Elementvorschläge, keine Beziehungen, 205 bewertete und 2.367 unbekannte Katalogeinträge. Die 205 Bewertungen umfassen 55 relevante und 150 ausdrücklich mit null bewertete Einträge. 40 Scoring-, ein Produktscoring- und 64 Relationscalls wurden tatsächlich beantwortet. Worker-Fenster: 1.451,050 Sekunden; Vereinigung der Relay-Intervalle: 1.441,717 Sekunden; interne Snapshotdauer: 1.450,427 Sekunden. Der gespeicherte Relationshinweis nennt 914 unfertige Suchpakete sowie 229 ausstehende und 23 ungeklärte Quell-/Zielsuchen. Die Berichtsvorlage bleibt `DRAFT_INCOMPLETE`, auch wenn eine interne Abschlussmetrik 100,0 meldet; dieser Wert bedeutet keine fachliche Vollständigkeit.

WQW-S2 war vor dem dritten Laufzeitverlust zugelassen worden, aber noch ohne lokales Journal. Nach Wiederanlauf lieferte die Wiederherstellungsabfrage eine verständliche Sperr-/Wiederholungsinformation ohne HTTP 500. Erst nach Ablauf der tatsächlichen 900-Sekunden-Claimfrist um 20:44:25,478 MEZ wurde genau ein normaler Retry angenommen: derselbe Auftrag, dieselbe V2 ID 4 und Versuch 2. Nach dem Ende von EA übernahm der unverändert einzelne Portfolio-Worker diesen Auftrag. Die vorherige Warteschlange war kein verlorener Auftrag und kein Anlass für einen zusätzlichen Dispatch.

WQW-S2 `89f99026-d0ad-4a0c-898f-9835c990fd36` wurde um 21:24:25,294 MEZ gespeichert: 28 Elementvorschläge, keine Beziehungen, 224 bewertete und 2.348 unbekannte Katalogeinträge. Die Bewertungen verteilen sich auf 57 relevante und 167 ausdrücklich mit null bewertete Einträge. 44 Scoring-, ein Produktscoring- und 64 Relationscalls wurden beantwortet. Wartezeit vor dem ausgewiesenen Versuch: 3.894,542 Sekunden; Worker-Fenster: 1.150,314 Sekunden; Vereinigung der Relay-Intervalle: 1.142,704 Sekunden. Offen bleiben 939 Suchpakete sowie 247 ausstehende und 22 ungeklärte Quell-/Zielsuchen. Die native Snapshot-Fortsetzung meldet `available:false`: Fehlgeschlagene, unbewertete oder abgebrochene Bewertungen erfordern eine eigene Entscheidung. Es wurde keine Fortsetzung gegen diese Sperre erzwungen.

EA bietet für S2 nativ eine reguläre, begrenzte Fortsetzung an. Nach dem gespeicherten WQW-S2 wurde am 3. Dezember um 21:25:52,867 MEZ genau ein `CONTINUE` angenommen: gleicher EA-Vorgang, Job `dfb977a7-4ea5-417a-b379-2387bcaf6f75`, Item 6 und V2 ID 6, Versuch 1 → 2, geprüftes Journal `c2fad1dc-d34a-38d1-9706-8e4e6967f521` mit Revision 291. Das ursprüngliche S2 bleibt eigenständig erhalten: 30 gehashte Originalbelege einschließlich aller elf Exporte liegen unter `EA-001/continuation-history/69d1668d-989d-4e91-87ef-6ba063eaae3a`; Manifest-SHA-256 `5acbce08232e1acd07e180d5cf70b1a502fa2c527c02b3ca49e6b0433d7a5cb0`. C1 speicherte am 3. Dezember um 21:32:12,204 MEZ den eigenen Snapshot `a523c2b5-3a80-4f98-a515-900a014414fe`, Status `PARTIAL`. 24 Elementvorschläge und eine separat modellgeprüfte Beziehung stehen im Graph. Die 205 bewerteten Einträge (55 relevant, 150 explizit null) und 2.367 unbekannten Einträge entsprechen S2. 64 neue Relationsaufrufe erschöpften das Gesamtbudget von 128. Offen blieben 1.823 Suchpaket-Einträge sowie 204 ausstehende und 48 ungeklärte Quell-Ziel-Suchen. Die Wartezeit vor Versuch 2 betrug 0,150 Sekunden, das Worker-Fenster 380,133 Sekunden, die vereinigte Relay-Wartezeit 373,765 Sekunden und die interne Snapshotdauer 379,315 Sekunden. S2 blieb bei erneutem GET bytegleich. Die Dauer des C1-Versuchs beschreibt eine Fortsetzung auf vorhandenem Stand.

### Durchgehende Wandzeit und spätere Browserbeobachtung

| Fall | Originaler Erfassungsbeginn (UTC) | Gespeichertes S2 (UTC) | Wandzeit einschließlich aller Zwischenstufen | Abstand zur ersten protokollierten S2-Browseransicht |
| --- | --- | --- | ---: | ---: |
| WQW | 17:47:47,077 | 20:24:25,294 | 9.398,217 s | 101,518 s |
| DR | 17:47:47,177 | 19:28:57,160 | 6.069,984 s | 1.408,185 s |
| EA | 17:47:47,230 | 20:05:14,996 | 8.247,766 s | 451,916 s |

Alle Zeitpunkte liegen am 3. Dezember 2026. Die Wandzeit enthält S1, Überarbeitung, Entscheidungen, Warteschlangen und Unterbrechungen. Die Browserprüfungen wurden bewusst erst später angesetzt; ihr Abstand zum Serverabschluss ist keine Renderlatenz. Rohbeleg: `s2-campaign-wall-and-browser-observation.json`. Die eigentlichen Tab- und Öffnungszeiten stehen separat in den jeweiligen Browseraufzeichnungen.

## Unabhängige fachliche Bewertung

Die Prüfung liest das Oracle erst außerhalb des Antwortgebers. Funktionen und gerichtete Pfade werden getrennt bewertet; die vollständigen Einzelbelege liegen unter `reference-baseline/evidence/oracle-review`.

| S1 | Alle Pflichtkriterien: erfüllt / teilweise / nicht erfüllt | Darin Pflichtpfade: erfüllt / teilweise / nicht erfüllt |
| --- | ---: | ---: |
| WQW | 3 / 8 / 9 | 0 / 2 / 6 |
| DR | 3 / 13 / 4 | 0 / 5 / 3 |
| EA | 4 / 10 / 7 | 0 / 2 / 6 |

WQW enthält modellgeprüfte Zugriffs-/Konnektivitätsvorschläge, aber keinen vollständig belegten Worker-, dauerhaften Übergabe-, Ergebnis- oder Betriebsweg. DR enthält Funktionen für unabhängige frühere Zustände und Prüfung, aber keine vollständige Kette von Erzeugung, Replikation, Auswahl des Wiederherstellungspunkts und Wiederherstellung. RPO ≤ 4 Stunden und RTO ≤ 24 Stunden bleiben geforderte Ziele; erreichte Betriebswerte wurden nicht gemessen. EA beschreibt unter anderem fristbezogene Aufbewahrung und die dauerhafte Kennungsverknüpfung, aber keinen vollständigen Auslagerungs-, Rückgriffs-, Beweiswerterhaltungs- oder Aussonderungsweg. Die fachliche Gleichwertigkeit der S1-Ergebnisse ist damit **nicht nachgewiesen**. Die erste Zählspalte umfasst Funktionen, Pfade und Qualitätskriterien; die Pfadspalte ist eine Teilmenge und wird nicht nochmals dazuaddiert.

DR-S2 wurde getrennt am eingefrorenen Teilstand und anschließend unabhängig gegengeprüft: 0 erfüllte, 11 teilweise und 9 nicht erfüllte Pflichtkriterien; darunter 0 erfüllte, 2 teilweise und 6 nicht erfüllte Pflichtpfade. Textlich benannte Fachprüfung der wiederaufgebauten Anwendung und Kontrolle der Zeitziele stützen DR-P7 teilweise. Die erhaltene Reihenfolge Fachprüfung vor Freigabe stützt DR-P8 teilweise, stellt aber keine verbundenen Freigabe-/Benutzerendpunkte her. Die Gegenprüfung korrigierte DR-P7 entsprechend; das Fehlen einer Graphkante allein verwirft nicht jede textlich belegte Teilwirkung. 30 Oracle-Zeilen, 90 aufgelöste Evidenzpointer und alle erhaltenen Anforderungszitate sind im Einzelbericht gebunden. Der frühe Stopp erklärt den wesentlich geringeren Analyseumfang; daraus folgt weder ein Qualitätsvergleich bei gleichem Budget noch eine Performanceverbesserung.

EA-S2: 4 erfüllte, 15 teilweise und 2 nicht erfüllte Pflichtkriterien; darunter 0 erfüllte, 6 teilweise und 2 nicht erfüllte Pflichtpfade. Dauerhafte Kennungsverknüpfung und fristgebundene Zwischenaufbewahrung sind textlich gut beschrieben. Offen bleiben unter anderem die bewertungsbefugte Stelle, ein tatsächlicher Rückgriffsendpunkt, paketgebundene Bestätigungs-/Kennungsrückgabe und die Kette von Kryptoprüfung und Erneuerung. Die sechs Teilpfade sind ausdrücklich Textbefunde, keine gespeicherten Graphkanten. Der Einzelbericht umfasst alle 30 kanonischen Kriterien, 420 aufgelöste Evidenzpointer und 237 exakt am V2-Text verifizierte Zitate. Fachliche Gleichwertigkeit ist auch für S2 nicht nachgewiesen.

WQW-S2: 3 erfüllte, 14 teilweise und 3 nicht erfüllte Pflichtkriterien; darunter 0 erfüllte, 7 teilweise und 1 nicht erfüllter Pflichtpfad. Annahme/Kennungsrückgabe, dauerhafte Haltung und Offenhalten unbestimmter Zielwerte sind belegt. Der Workerweg vom Lesen der Eingabe bis zum Schreiben von Zustand und Ergebnis fehlt weiterhin, ebenso der geplante Fremd-ID-Negativtest und ein durchgängiger Ablauf. Die sieben Teilpfade beruhen auf gerichteten textlichen Teilwirkungen, nicht auf erfundenen Kanten. Alle 29 kanonischen Kriterien, 406 Evidenzpointer und 233 Zitate wurden einzeln geprüft. Keine erreichten Betriebswerte oder vollständige Architektur werden aus Katalogscores abgeleitet.

EA-C1 wurde separat an allen 30 kanonischen Kriterien geprüft. Die Einstufungen entsprechen S2 (4 erfüllt, 15 teilweise, 2 nicht erfüllt, darunter 0 / 6 / 2 Pflichtpfade). Die neue Beziehung `CR-1008 → SUPPORTS → BR-1228` beschreibt die Rechercheberechtigung der Behördenrolle. Die Suchprüfung meldet `VERIFIED`, das gespeicherte Mapping `PROPOSED` ohne fachliche Freigabe. Der Abruf des identifizierten Pakets aus dem Zwischenarchiv bleibt unbelegt. Der C1-Bericht bindet 475 native Kriterienpointer und 239 am V2-Text geprüfte Zitate einschließlich beider Kantenbelege. Nachweise im Evidenzpaket unter `oracle-review/EA-001-c1.json`.

## Zeitgrenze, Unterbrechung und Wiederherstellung

Ein separater Lauf mit der tatsächlich wirksamen Eigenschaft `taxonomy.analysis.runtime.maximum-duration-seconds=35` endete nach 40.561 ms und fünf echten Modellantworten kooperativ. Der native WQW-Snapshot `af540a87-3750-4c56-a1dc-bb3e39ae7a8d` ist lesbar und `PARTIAL`, mit dem ausdrücklichen frühen `TIME_LIMIT`-Grund. Der etwas spätere Abschluss folgt der noch laufenden Anfrage; die Grenze ist kein gewaltsamer Prozessabbruch. Die ursprüngliche UI-Matrix umfasste Deutsch/Englisch, 1.280/390 Pixel und erstes Öffnen/Reload/Direktlink, insgesamt zwölf Zustände. Sie belegte die oben korrigierte fehlende lokale Erklärung.

Für den Wiederaufnahmetest wurden nach zwei gespeicherten Antworten und einer dritten offenen Modellfrage ausschließlich die separate Test-JVM angehalten und die native kurze Berechtigungsfrist abgewartet. Eine verspätete Antwort des alten Workers durfte den Portfolio-Eintrag nicht mehr abschließen. Nach geordnetem Stopp wurden 25 Dateien mit zusammen 214.915.114 Bytes nativ kalt gesichert, verifiziert und in eine unabhängige Instanz wiederhergestellt. Manifest-SHA-256: `be8c7c3e42f689395ab299238448a13a51fd900475942d321599f10828c725ce`. Anmeldung, Projekt, ursprüngliche Version und Auftrag waren lesbar; bis zur ausdrücklichen Entscheidung entstanden dort null automatische Provider-Anfragen. Eine fehlende Entscheidung wurde mit HTTP 400 abgelehnt.

`RETRY` und `SKIP` wurden auf getrennten Kopien desselben gebundenen Auftrags ausdrücklich gewählt. Bei RETRY wurde die angenommene POST-Antwort im Testtransport verworfen; anschließendes Lesen bestätigte denselben Job mit Versuch 2. Die ersten zwei akzeptierten Prompts wurden nicht erneut gefragt, die unsichere dritte Frage genau einmal. SKIP fragte diese dritte Frage nicht erneut. Der erste RETRY-Versuch wurde jedoch durch einen **Harnessfehler vorzeitig gestoppt**; das nachfolgend gespeicherte Teilresultat enthält daraus entstandene Providerfehler und gilt nicht als regulär abgeschlossener Gegenversuch. Originalbelege bleiben erhalten. Der erneute RETRY-Gegenversuch und der SKIP-Zweig sind inzwischen mit echten gespeicherten Ergebnissen abgeschlossen.

| Abschluss nach den zusätzlichen Laufzeitverlusten | RETRY-Gegenversuch | SKIP |
| --- | --- | --- |
| Ursprünglicher Job, in beiden getrennten Datenkopien | `2e9f4a15-7466-46af-99c7-bd8b9bb862ab`, Versuch 4 | derselbe ursprüngliche Job, Versuch 4 |
| Gespeicherter Snapshot | `bddb2af3-fd90-4c36-9aea-0f6d28617799` | `8a923596-b14b-4b7b-9292-b5b8461fd368` |
| Status / Relationscalls | `PARTIAL`, 64/64 | `PARTIAL`, 64/64 |
| Knoten / Beziehungsvorschläge | 17 / 3 | 13 / 4 |
| Erneute Provideranfragen zu den ersten beiden akzeptierten Antworten | 0 / 0 | 0 / 0 |
| Wiederholung der ursprünglich unklaren dritten Frage | genau 1 | 0 |
| Erhaltene ursprüngliche Auslassung | keine SKIP-Entscheidung | dieselbe Frage bleibt `skipped=true`, `outcomeUncertain=true`; abhängige Katalogarbeit bleibt offen |

Die abschließenden GET-Prüfungen binden Quelle, ursprünglichen Job, Versuch und Snapshot. Erst danach wurden beide JVM-Paare geordnet beendet; HSQL meldete `modified=no`, ohne Lock- oder Logdatei. Beide letzten Datenstände wurden zusätzlich nativ kalt gesichert und verifiziert: RETRY 25 Dateien/255.598.955 Bytes, Manifest-SHA-256 `8ae3cd98f687ab36d266072d86f6b51d6bb365a0e74963654cd799a060ad3f68`; SKIP 25 Dateien/254.287.344 Bytes, Manifest-SHA-256 `ca9655c380ed6990a42f96d5b4d8ceb52632b8817d3c3b9769ac78e7a152e3c5`. Die vollständigen Wandzeiten seit dem ursprünglichen Start betragen 5.195,008 bzw. 5.028,170 Sekunden und enthalten die gezielte Pause sowie zusätzliche Unterbrechungen. Das sind keine ungestörten Performancevergleiche. Auch die frischen Modellbewertungen unterscheiden sich inhaltlich, unter anderem bei CP-1023; die unterschiedliche Graphgröße lässt sich nicht allein auf RETRY/SKIP zurückführen.

Der lange Hauptlauf wurde um etwa 19:55 MEZ unerwartet mit Signal 9 beendet. Kurz davor meldeten mehrere JVMs lange Hikari-Housekeeper-Verzögerungen. Signal 9 allein belegt weder Java-Heapmangel noch einen bestimmten externen Grenzwert. Eine unbereinigte Dateikopie von 456.563.465 Bytes wurde vor dem Neustart gehasht gesichert; sie ist **kein verifiziert konsistentes Cold-Backup**. Beim Start desselben Pakets blieben alle drei V1/S1 und der abgeschlossene WQW-Vorschlag erhalten. DR setzte denselben Überarbeitungslauf fort; sein achter Checkpoint war vor dem Ausfall tatsächlich gespeichert. Es wurde kein neuer Auftrag blind erzeugt. Der Ausfall und die Zeit ohne Worker bleiben Teil der Kampagnenwandzeit.

Gegen 20:08–20:09 MEZ gingen anschließend sämtliche noch laufenden Command-Sessions verloren. Fehlende Session-Handles und stehen gebliebene HSQL-Heartbeats belegten die Unterbrechung; ein Prozess-Exitcode lag für diesen zweiten Ausfall nicht vor. Vor dem nächsten Start wurden alle drei betroffenen Datenstände bytegleich kopiert und gehasht (456.166.797 / 215.557.722 / 218.883.422 Bytes), wiederum als unbereinigte Sicherung gekennzeichnet. Die Hauptanwendung bewahrte alle bisherigen Ergebnis-IDs und den 39. DR-Überarbeitungscheckpoint. Bei den Edge-Aufträgen zeigte die native Wiederherstellung jeweils genau eine neu unklare Frage. Nach erneuter reiner Prüfung wurde ausschließlich diese Frage einmal ausdrücklich mit `RETRY` freigegeben; beide Aufträge erhielten Versuch 3 im ursprünglichen Job. Die früher übersprungene SKIP-Frage blieb ausgeschlossen. Die ursprünglichen Abschnitte, zusätzlichen Unterbrechungen und diese Entscheidungen stehen getrennt in der Evidenz.

Gegen 20:29 MEZ trat ein weiterer Verlust sämtlicher laufender Command-Sessions auf, ebenfalls ohne erhaltenen Exitcode oder belegte Ursache. Nachweislich veraltete Lock-Heartbeats wurden vor dem nächsten Start geprüft; keine aktive Sperre wurde gelöscht. Die drei unbereinigten Datenkopien umfassen 481.311.543 / 218.406.971 / 221.596.952 Bytes. DR-S2, alle bisherigen Versionen, Quittungen und Synthese-Teilergebnisse blieben erhalten. Die Edge-Fälle wurden erneut ausschließlich für ihre jeweils neu unklare Frage freigegeben und anschließend als Versuch 4 im ursprünglichen Job abgeschlossen. Die ursprünglich mit SKIP ausgelassene Frage blieb ausgeschlossen. Die drei zusätzlichen Unterbrechungen werden nicht mit der gezielten Lease-Wiederaufnahmeprobe gleichgesetzt.

Vor dem ersten langen Hauptlauf fehlte die vom Drehbuch geforderte vollständige Cold-Sicherung mit Restore-Probe. Diese Abweichung bleibt trotz der späteren erfolgreichen Wiederherstellungen bestehen.

**Abschließende Hauptlauf-Sicherung.** Vor dem Stopp wurden 30 autorisierte native GET-Antworten als Vergleichsstand gesichert. Sie umfassen Projekt und Anforderungen, Versionen, Vorschläge, Übernahmen, Vorgänge und alle sieben Snapshots einschließlich EA-C1. Die Quellinstanz wurde am 3. Dezember geordnet beendet (beobachtet um 20:35:52,640 UTC, Exitcode 0 und sauberer HSQL-Status). Das native Cold-Archiv umfasst **25 Dateien und 611.598.190 Bytes**, Manifest-SHA-256 `662e2b8e41a1719dce522777a3fa0978002a1118417f1ebdd1e23b35078961da`. Capture, Verify und Restore liefen mit dem Ausgangspaket.

Auf der separat gestarteten Wiederherstellungskopie wurden alle 30 Antworten nach Anmeldung vollständig als JSON verglichen. **30/30 waren inhaltlich gleich, 22/30 auch bytegleich.** Der Modellanfragezähler blieb vor und nach diesen Lesezugriffen bei null. Die Quelle blieb unverändert. Diese Aussage gilt für den HSQL-Restore derselben Anwendungsversion und diesen Leseumfang. Die Belege liegen unter `final-backup/source-read/read-set.json`, `final-backup/root-stop-receipt.json`, `final-backup/cold-capture.json` und `final-backup/restore-readback-verified.json`.

## Ansichten und Exporte

WQW, DR und EA wurden im nativen Browser bei 1.280 und 390 Pixeln durch die fünf Anforderungsreiter und die gespeicherte Arbeitsansicht geöffnet, nach Reload erneut gelesen und als SVG heruntergeladen. WQW wurde zusätzlich bei 320 Pixeln sowie über die Katalogansichten und Tastaturaktionen geprüft. Die WQW-SVG-Downloads am Desktop und mobil sind bytegleich (SHA-256 `8e1a42c2318b62f4c96b0ca384ce5ddb7e2957d317581d4a6ca7ed529af30768`). Die bei EA zuerst gestartete Probe las den Snapshotbezeichner vor dessen Speicherung im Harness-State und ließ die Arbeitsansicht aus; eine Wiederholung scheiterte später im Browser. Nach Wiederherstellung und Korrektur der Login-Wartebedingung lief die begrenzte EA-Wiederholung in 24,041 Sekunden vollständig durch: je acht Screenshots, gespeicherte Quelle nach Reload und beide SVG-Downloads mit SHA-256 `831de3aabc34d97830d5e87d7f0b365da2474da125e2c72a778a03f74ea9c525`. Dabei wurden keine HTTP-Fehler, aber durch Navigation abgebrochene Hintergrundrequests (`NS_BINDING_ABORTED`) und entsprechende Diagnose-Konsolenmeldungen protokolliert. Die frühen Fehlversuche bleiben erhalten.

Je S1 wurden elf tatsächlich angebotene Anhänge heruntergeladen: Entscheidungsbericht als DOCX/HTML/JSON/Visio sowie Workbench-SVG/PDF, ArchiMate-XML und Paket, VSDX und Paket sowie Source-Coverage-JSON. Status, vollständige Bytes, MIME-Typ, Hashes, Quellbindung und Struktur wurden überprüft. Richtung und deklarierte Verluste wurden gegen das jeweilige Mappingprofil geprüft. Ein Snapshot-QEA-Export wurde von diesen Routen nicht angeboten; daraus entsteht kein bestandener Sparx-Test.

DR-S2: Alle elf Anhänge sind heruntergeladen und strukturell geprüft. Ein zuerst falsch negativer Prüfhelfer suchte in PDF/SVG nur das deutsche Wort „Teilergebnis“; tatsächliche PDF-Textextraktion und SVG-XML enthalten ausdrücklich `PARTIAL`. Ein fehlendes Teilstatuslabel wird daher nicht als Exportfehler berichtet. Alle drei PDF- und 36 DOCX-Seiten wurden gerendert und in beschrifteten Kontaktbögen inspiziert, PDF-Seite 2 und DOCX-Seite 30 zusätzlich vollständig geöffnet. Teilstatus, vollständige Quelle, offene Fragen und `MEMORY_PRESSURE` sind sichtbar. Die vier unverbundenen Prozessvorschläge belegen kein dichtes Diagramm. Der native Browserlauf bei 1.280 und 390 Pixeln bestand in 25,033 Sekunden mit fünf Reitern, gespeicherter Arbeitsansicht, Reload und bytegleichen SVG-Downloads (SHA-256 `b781fb7d6da4cfbc1695d35fc16cda6d865960b0edb5410479ea3c96ffc109fc`). Es gab keine HTTP-Fehler; durch Navigation abgebrochene Diagnose-/Rollenkontextabfragen wurden als Konsolenmeldungen erhalten. Der deutsche Bildschirm zeigt den Teilstatus und weiterhin die englische rohe Speicherdiagnose. Die lokale TIME_LIMIT-Korrektur ändert diese andere Stoppursache nicht.

WQW: Alle zehn Seiten der PDF sind mit Poppler gerendert; alle 78 Seiten der DOCX mit LibreOffice. Sämtliche Seiten wurden in beschrifteten Kontaktbögen inspiziert, ausgewählte Seiten zusätzlich in voller Auflösung. Teilstatus, Zusammenfassung vor den langen Verzeichnissen und die drei einzeln beschrifteten Beziehungen sind sichtbar. Ein anfänglicher Verdacht auf abgeschnittene Fußzeilen bestätigte sich nicht: Glyphengrenzen aller 78 Seiten liegen innerhalb der Seite, und die vollständig geöffnete letzte Seite zeigt „Seite 78 / 78“. Das dünne Ergebnis belegt kein kollisionsfreies dichtes Diagramm. Microsoft Word, Microsoft Visio, Archi und Sparx wurden nicht gestartet; deren native Verbraucherabnahme bleibt ungeprüft.

EA-S2: Elf native Exporte sind gespeichert und strukturell geprüft. Der Browserlauf bei 1.280 und 390 Pixeln bestand in 26,043 Sekunden mit fünf Reitern, gespeicherter Arbeitsansicht, Reload und bytegleichen SVG-Downloads (SHA-256 `118b0b7274ab6ee2796d71ce23e0afb95cfb68422de77b7212606d95ba69c256`). Keine HTTP-Fehler; mobil bleibt eine Diagnose-Konsolenmeldung protokolliert. Alle zehn PDF-Seiten wurden als Kontaktbogen geprüft, Seiten 1 und 4 zusätzlich in voller Auflösung. Die drei Diagramm- und sieben Inventarseiten zeigen Teilstatus, vollständige Quelle und offene Fragen. Die 158 DOCX-Seiten wurden auf zehn Kontaktbögen und 13 ausgewählten Einzelbildern unabhängig geprüft. Teilergebnis und Herkunft sind sichtbar; keine vollständig leere Seite oder großflächige Überlagerung fiel in der Übersicht auf. Offene Ergonomiebefunde bleiben: kaum gefüllte Baumseiten 70/71/78, ungünstige Wortumbrüche auf Seite 8, rohe Listen-/Hervorhebungszeichen auf Seite 84 und ein englischer technischer Hinweis auf Seite 145. Die Detailaussage zur Lesbarkeit gilt für die separat geprüften Seiten, nicht für eine Wort-für-Wort-Abnahme aller 158 Seiten.

WQW-S2: Elf Exporte und ihre nativen Versions-/Snapshotbindungen sind geprüft. Der Browserlauf bei 1.280 und 390 Pixeln bestand in 22,042 Sekunden, einschließlich fünf Reitern, gespeicherter Arbeitsansicht und Reload. Keine Page-/Konsolen- oder HTTP-Fehler wurden aufgezeichnet; beide SVG-Downloads sind bytegleich (SHA-256 `748a43849571b9cf29c2bdbe9c0cd483d313f2dbbd22509897b6e335b5f7151c`). Alle elf PDF-Seiten wurden in der Übersicht geprüft, Seiten 2 und 4 zusätzlich vollständig. Die 159 DOCX-Seiten wurden auf zehn Kontaktbögen und 15 ausgewählten Einzelbildern unabhängig geprüft. Teilstatus, 28 Elemente ohne Beziehungen und die 939 offenen Suchpakete bleiben erkennbar. Offene Ergonomiebefunde: große Leerflächen auf Seiten 68/76/159, Wortumbrüche auf Seite 8, rohe Listenzeichen auf Seite 82 sowie englische technische Erläuterungen auf Seiten 143/153. Auch dies ist eine LibreOffice-/Poppler-Prüfung, keine native Word-Abnahme.

EA-C1: Elf native Exporte wurden strukturell geprüft. Firefox öffnete die fünf Reiter sowie die gespeicherte Arbeitsansicht mit Reload bei 1.280 und 390 Pixeln. Beide SVG-Downloads sind bytegleich (SHA-256 `c28c65864ae81b58aa9e8221443447e0ca4a8bed53172f2107fe6ce95bffe6d1`). Pro Viewport blieb eine Diagnose-Konsolenmeldung, dazu durch Navigation abgebrochene Requests. Der Mitschnitt weist keine HTTP-Fehler aus. Alle elf PDF-Seiten wurden auf dem Kontaktbogen geprüft, die Seiten 2 und 10 zusätzlich in voller Auflösung. Diagramm und Inventar zeigen Richtung, Status und den auf Recherche begrenzten Zweck der Beziehung. Für die 160 DOCX-Seiten wurden alle zehn Kontaktbögen und 14 Einzelbilder geprüft. Seite 145 zeigt den Pfeil von CR-1008 zu BR-1228. Auf den Seiten 153–155 sind Vorschlagsstatus und Herkunft nachvollziehbar. Auf der Schlussseite 160 stehen zwischen Kopf- und Fußzeile lediglich zwei leere Tabellenzellen. Das bleibt ein offener Layoutbefund. Einzelbelege unter `EA-001/visual-review-c1/pdf-browser-inspection.json` und `oracle-review/EA-001-c1-docx-visual-review.json`.

Die semantischen Hashes aller sieben S1/S2/C1-Graphen stehen mit ihren Profilen in `snapshot-graph-hashes.json`. `taxonomy-canonical-graph-v1` der Workbench und `taxonomy-frozen-graph-v1` des Entscheidungsberichts sind getrennte Hashprofile; verschiedene Werte bedeuten nicht automatisch unterschiedliche Layouts oder einen Datenverlust.

Offener Exportbefund: Die aus dem echten frühen TIME_LIMIT-Snapshot erzeugten deutschen und englischen HTML-Berichte sowie Source-Coverage-JSON weisen den Teilstatus aus, transportieren aber den frühen Stoppgrund nicht. Dieser Befund wurde im Firefox-Rendering der echten HTML-Anhänge bestätigt und ist durch die UI-Korrektur noch nicht behoben.

## A–J-Abdeckung des Referenzdrehbuchs

Die Zeilen folgen Abschnitt 2 des Drehbuchs. Drei vollständige Versionsfolgen und die ergänzende EA-Fortsetzung sind nachvollziehbar. Fachlich vollständige Durchläufe bleiben bei **0/3**. Die fehlenden Live-Varianten verhindern eine Vollabnahme.

| Schritt | Tatsächlich ausgeführt und belegt | Grenze oder offene Variante |
| --- | --- | --- |
| A · Anforderung erfassen | Für alle drei Fälle UTF-8-Originaltext, V1, Datenbankkennung und Hash gegen den Korpus geprüft. | Der vorgeschriebene Vorab-Restore fehlte. Die spätere Sicherung ist oben gesondert belegt. |
| B · Erste Analyse starten | Drei echte S1-Operationen mit Profil-, Provider- und Zeitbindung. Prompts, Antworten und Statuswechsel sind archiviert. Ein separater Edge-Lauf erreichte den kooperativen TIME_LIMIT. | Die Live-Matrix für manuellen Analyseabbruch, unbekannten Verbindungsstatus und alle Fehlerantworten ist unvollständig. TIME_LIMIT betrifft ausschließlich die speziell konfigurierte Probe. |
| C · Erstes Ergebnis öffnen | Alle drei S1 als separate Snapshots per GET gelesen. Terminalstatus, bewertete Einträge, unbekannte Arbeit und Relationszustand dokumentiert. | Beim übergeordneten DR-S1-Vorgang steht nach der Unterbrechung weiterhin `selectedSnapshotId:null`. Der S1-Snapshot und die Bindung am Auftrag sind lesbar. Die Wiederherstellung der übergeordneten Auswahl ist offen. |
| D · Klärung und Präzisierung | WQW und DR erhielten beim Autorenfragebogen ohne passende Fragen jeweils HTTP 409. EA lieferte fünf Autorenfrage-IDs. DR bewahrte seine Überarbeitungscheckpoints. Bei EA blieben 34 NODE-Teilantworten nach Synthesefehler erhalten. | Bei EA kam die übernommene Revision durch ausdrücklich gekennzeichnete manuelle Bearbeitung zustande. Eine erfolgreiche automatische Synthese dieses Stands ist unbelegt. |
| E · Fragen am Falltext prüfen | In den drei Quellprüfungen wurden jeweils null neue Antworten eingereicht. Nicht festgelegte Last, Fristen, Produkte und Zuständigkeiten blieben offen. Bei EA blieben fünf IDs für vier verschiedene Fragetexte erhalten. | Interaktive Antwortvarianten wie Auswahlwechsel mit `OTHER` wurden in diesen Referenzfällen nicht vollständig live ausgeführt. |
| F · Präzisierung übernehmen | Für alle drei Fälle erste Vorschau verworfen, V1 unverändert gelesen, anschließend V2 bewusst bestätigt und Quelltext sowie Übernahmequittung geprüft. Bei EA wurden die fachliche Versionsnummer 1 und Datenbank-ID 3 im Browser unterschieden. | Im getrennten EA-Restore-Klon belegte Versuch 004 Dialog, Hauptbestätigung und Verlauf für V2 bei bereits aktiver V3. Die Textprüfung im DOM ist vollständig. Versuche 002 und 003 bleiben getrennte Harnessfehler. |
| G · Neu analysieren | Alle S2 an die jeweilige V2 gebunden. Historische S1 blieben lesbar. WQW wurde nach Unterbrechung vor dem ersten Journal explizit im ursprünglichen Job wiederholt. EA-C1 führte denselben Job und dasselbe Item auf unveränderter V2 fort. | Alle S2 und C1 blieben `PARTIAL`. Die separate RETRY-/SKIP-Probe, die EA-Budgetfortsetzung und die Sperre nach DRs Speicherstopp haben unterschiedliche Voraussetzungen. |
| H · Quellen, Ansichten und Exporte | Sieben Snapshotstände mit jeweils elf Anhängen. Native Snapshot-Workbench, Direktaufruf bzw. Reload, SVG-Downloads, strukturelle Formatprüfungen und die oben benannten Firefox-, PDF- und DOCX-Sichtproben sind einzeln belegt. | Kein vollständiges Kreuzprodukt aus acht Ansichten, drei Quellmodi, Berechtigungen, Fehlern und Gerätelagen. Dichte Architekturen, Screenreader, durchgängige Tastaturbedienung A–H, alle Zoomvarianten sowie native Importe in Word, Visio, Archi und Sparx wurden in dieser Kampagne nicht vollständig bzw. nicht live abgenommen. |
| I · Unabhängig bewerten | Funktionen, Wirkungsrichtung aller Pflichtpfade, Qualitätskriterien, Alternativen, Ausschlüsse und notwendige Betriebsnachweise an S1/S2 sowie EA-C1 geprüft. Versionen, Begründungen und Graphstand bleiben pro Snapshot getrennt. | Kein vollständig belegter Pflichtpfad. Tatsächliche Betriebswerte wie Wiederherstellungszeiten, Datenverlustgrenzen oder Lastverhalten brauchen eigene Prüfungen. |
| J · Korrigieren und wiederholen | Selektive Backend-Regressionen und Komponentenmessungen sowie kontrolliertes HTTP-/Browser-Vorschau-A/B. Frühen TIME_LIMIT-Hinweis, Reiterkontrast und 320-Pixel-Überlauf am korrigierten Build in 18 Browserkombinationen erneut geprüft. | Kein eigener Vorher/Nachher-Versuch für den Architekturrenderer. Native Diagramme wurden geöffnet, exportiert und gesichtet. Die Vorschau-A/B-Messung erfasst einen anderen Ausführungspfad. Für vollständige Architekturzyklen und Rendergeschwindigkeit liegt kein Beschleunigungsnachweis vor. |

Nach der bestandenen Klonprobe 004 endete die Test-JVM unerwartet mit Signal 9; beobachtet wurde dies um 20:56:28 UTC. Der Supervisor meldete den Prozessverlust und beendete sich anschließend mit Exitcode 0. Das ist kein geordneter Anwendungsstopp. Der zusätzliche reine Screenshot-Nachtrag 202 war noch nicht angenommen und wurde nicht ausgeführt. Die Ursache des Prozessverlusts ist unbekannt. Die vollständigen nativen und DOM-Belege aus 004 bleiben erhalten; deren ursprüngliche Screenshots zeigen den langen Formularausschnitt, jedoch nicht die außerhalb des Ausschnitts liegenden Zielversionszeilen. Die abgeschlossene passive Wiederherstellung und das zuvor gesicherte Originalarchiv sind von diesem späteren Klonverlust getrennt.

Bei WQW-S1 wurden die Katalogansichten Liste, Tabs, Sunburst, Baum und Entscheidung bei 390 und 320 CSS-Pixeln tatsächlich geöffnet. Ohne aktuelle Analyse war die Zusammenfassung dort nicht verfügbar. Geprüft wurden der leere Modus `analysis`, der gespeicherte Modus `snapshot` mit Reload und der Modus `working` sowie Tastaturfokus auf einem Knoten und die Beziehungen in der Detailansicht. Eigene Belege stehen unter `WQW-001/matrix-s1-1796322135640/report.json`. Die versuchten nativen Zoom-Tastenkürzel änderten im Headless-Firefox die erfassten Viewport- und Pixeldichtewerte nicht. Für 200 % und 400 % ist der Live-Zoom damit `NICHT_AUSGEFÜHRT`. Eine echte Screenreadersitzung wurde ebenfalls nicht ausgeführt (`WQW-001/ergonomics-1796322841085/report.json`).
