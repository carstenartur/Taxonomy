# Referenzlauf und Performanceprüfung vom 3. Dezember 2026

**Zwischenstand, kein vollständiger Abnahmebericht.** Die Kampagne nach dem [Referenzdrehbuch](../testing/reference-architecture-playbook.md) läuft noch. Die zwei unten beschriebenen Komponentenoptimierungen sind umgesetzt, gezielt getestet und unabhängig geprüft. Durchgehende Referenzfälle bis zur Neuanalyse: **0/3**. Ein bestandener Komponententest ersetzt weder einen vollständigen fachlichen Pfad noch eine Live-Wiederaufnahme oder Fremdprogramm-Abnahme.

## Bindung und Messumgebung

Der unveränderte Ausgangsbuild stammt von `03d626544cdcaa85f3c7da8d1d90af32e3babaf3`, Tree `2df0e509fc536892a2231f5c62eed5a2fc2ba925`. SHA-256 des gestarteten Anwendungspakets: `ca1b6b375c7b215a3d5e5b3efac1235ff8a1fb294d2f63d3c553cebc8d9a74c3`. Die lokalen Implementierungscommits sind `b28ab0500b` und `8cfdce917b9fbe7a5a08a93196793d33251cfb5e`. Der finale Vergleichsbuild wird gesondert mit Commit, Tree, Paket- und Modulhash gebunden.

Java: Temurin 25.0.5+8. Maven Wrapper: 3.10.2. Anwendung: Spring Boot 4.2.0, HSQLDB-Dateiprofil, 2 GiB maximaler Heap, vier aktive Prozessoren. Der produktive Katalog enthält 2.572 Einträge aus acht Blättern; Embeddings sind abgeschaltet. STANDARD-Profil, höchstens 50 Architekturelemente, ein Verifikationsdurchlauf. Relationsbudget: 64 neue Calls je Abschnitt, 128 insgesamt, keine automatische Fortsetzung. Ein normaler Portfolio-Worker bearbeitet Analysen und Überarbeitungen nacheinander.

Die echten Anwendungsprompts gehen über den Assistant Completion Relay an einen isolierten Antwortgeber. Eingesetzt ist `gpt-6.2-sol`; die in der Anwendung protokollierte Transportkennung lautet `assistant-relay-20261203`. Originaltext und Prüforacle bleiben getrennt. Mock, Replay und lokal vorgefertigte Modellantworten werden nicht benutzt. Dieser Lauf ist **kein vLLM- oder Inferenzbenchmark**. Rohzeiten, Prompt-/Antwort-Hashes und ausgelieferte Relay-Belege bleiben erhalten.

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

## Bereits ausgeführte Prüfungen

| Maven-Lauf | Umfang | Ergebnis |
| --- | --- | --- |
| Ungefiltertes Knowledge-Modul mit Abhängigkeiten | 4.382 Tests, darunter 1.026 Knowledge und 1.724 Workspace | keine Fehler oder übersprungenen Tests |
| Abschließende Katalog-Regressionen | 35 Knowledge, 8 Preview-Verträge, 11 Journal-Integrationen; zusätzlich drei Messforks | keine Fehler oder übersprungenen Tests |
| Quellstand und direkte Admission-Verbraucher | 51 Workspace, 27 Analysis-API, 29 App-Tests | 107 erfolgreich |
| Ergänzende Drehbuch-Regressionen | 4.100 JavaScript-Verträge und 128 Tests für Fristen, Wiederaufnahme, Call-Ledger, Root-Navigation und Klärungszuständigkeit | 4.228 erfolgreich |

Die Zahlen beschreiben einzelne Läufe mit teilweise überlappenden Testmengen. Sie sind nicht zu einer Anzahl unterschiedlicher Tests zu addieren. Paketierung erfolgt separat mit ausdrücklich übersprungenen Tests; deren Erfolg wird nicht als zusätzlicher Testlauf gewertet.

Die reproduzierbaren Maven-Aufrufe und endgültigen Live-Ergebnisse werden nach Ende der Kampagne ergänzt. Testlogs und Rohsamples befinden sich im Evidenzpaket; Zugangsdaten werden getrennt gehalten.

## Bisheriger Live-Stand

Die drei ursprünglichen UTF-8-Anforderungen wurden unverändert als V1 angelegt. WQW-001 ist als S1 `PARTIAL` gespeichert: Snapshot `41428e5f-4332-4905-952c-951dbb6af9f6`, 13 Architekturelemente, drei separat geprüfte Beziehungen. 64/64 Relationscalls wurden verwendet. 71 Suchaufgaben bleiben ausstehend, zehn ungeklärt. Der globale `stopReason` ist leer; Budget und PAUSED-Zustand sind separat belegt. Daraus wird kein `TIME_LIMIT` abgeleitet.

WQW S1 benötigte serverseitig etwa 794 Sekunden. Innerhalb des aufgezeichneten Worker-Fensters von 794,786 Sekunden entfallen 786,281 Sekunden auf die Vereinigung der 89 Relay-Warteintervalle; der Rest beträgt 8,505 Sekunden. Dieser Rest ist keine CPU- oder Inferenzzeit. Erste Terminalbeobachtung und erste Browseröffnung liegen später und bleiben mit ihren eigenen Zeitstempeln erhalten.

Die gespeicherte Ansicht ließ sich am Desktop und bei 390 Pixeln per Tastatur öffnen, nach Reload wieder lesen und als SVG herunterladen. Die beiden SVG-Downloads sind bytegleich. Elf angebotene Exporte wurden abgerufen. PDF und DOCX sind in unabhängigen Renderern geöffnet; vollständige Verbraucher- und Layoutabnahme ist noch nicht behauptet. Die Oracle-Bewertung läuft getrennt.

Vorläufige native Live-Vorschau: reine HTTP-Mediane aus je 30 warmen Samples betragen 37,75 ms (WQW), 27,54 ms (DR) und 23,21 ms (EA). Im Browser betragen die Mediane aus je fünf warmen Samples einschließlich tatsächlicher Eingabe, Antwort und zwei Animationsframes 150,55–166,48 ms am Desktop und 164,05–166,78 ms bei 390 Pixeln. Der endgültige Vergleich erfolgt mit dem kombinierten Paket; frühere Kandidatenmessungen unter wechselnder JVM-Erwärmung sind kein kausaler Nachweis einer HTTP-Beschleunigung.

**Noch offen:** V2/S2 für alle Fälle, abschließende fachliche Bewertung, vollständige Live-Fehler-/Wiederaufnahmematrix, tatsächlicher TIME_LIMIT-Stopp, Schlussvergleich und Laufzeitsicherung mit Wiederherstellungsprobe. Nicht ausgeführte Punkte bleiben ausdrücklich offen.
