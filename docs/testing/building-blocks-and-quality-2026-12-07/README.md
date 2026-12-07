# Architekturbausteine und fachliche Qualitätsprüfung – 7. Dezember 2026

## Ergebnis

Die neue Funktion unterstützt versionierte, vollständige Architekturteilgraphen:
Definition, Veröffentlichung über den bestehenden Repository-Workflow, Auswahl
eines unveränderlichen Quellstands, Schnittstellenbindung, Vorschau, Übernahme,
explizite Aktualisierung und Organisationsregeln. Die fachliche Pfadsuche kann
von einem bestätigten Endübergang nach einem fehlenden Anfang suchen. Unvollständige
Pfade erhalten konkrete Diagnosen.

Die unabhängige Prüfung der erzeugten Referenzarchitekturen zeigt zugleich eine
klare Grenze: **Keiner der drei Fälle erreicht im untersuchten Budget bereits
einen vollständig belegten Haupt- und Ausnahmeweg.** Alle sechs Snapshots bleiben
`PARTIAL`; alle sechs kriteriumsgebundenen Bewertungen haben `usableDraft=false`.
Der neue Beschaffungslauf enthält einen zusätzlich geschlossenen Teilpfad. Das
ist ein überprüfbarer Fortschritt, aber keine fachliche Abnahme des Gesamtfalls.

Die Bedienung ist in der [deutschen Anleitung](../../de/ARCHITECTURE_BUILDING_BLOCKS.md)
und der [englischen Anleitung](../../en/ARCHITECTURE_BUILDING_BLOCKS.md) beschrieben.
Die Implementierung und ihre weiteren Prüfungen gehören zu
[PR #1665](https://github.com/carstenartur/Taxonomy/pull/1665).

## Nachvollziehbare Vergleichsstände

| Stand | Lokaler Quellcommit der eingefrorenen Anwendung | Git-Baum |
|---|---|---|
| Baseline | `4611e693727b7dd114466f152184f99828bdae53` | `ddfad60cb786fc2427ddae169e67293f4e72306c` |
| Kandidat | `fcf741f2e555f9e71c2d0369f18f535914a9626d` | `33f2a154e778ae72f28bb6e934643f95971ead76` |

Der zunächst veröffentlichte PR-Commit
`c3d8632758cdf3846d1d7a11df0e6aabb6324f0a` hat exakt denselben Baum wie der lokale
Kandidat. Die Commit-Identitäten unterscheiden sich wegen der Veröffentlichung
über Git Data; sie werden nicht gleichgesetzt. JAR-Hashes, ursprünglicher
Quellcommit und der beim Start saubere Arbeitsstand liegen in den Evidenzarchiven.
JAR, Features und Plugins wurden vor dem Start in eine getrennte Distribution
kopiert, damit nachfolgende Paketierung die laufende Anwendung nicht verändert.

Die später aus der Codeprüfung entstandenen Korrekturen an Regelentfernung,
Schnittstellenverträgen, Organisationswurzeln, Hilfe und Eingabeerhalt werden
separat getestet. Hinzu kommen Korrekturen aus dem Vorgänger-PR zur Erhaltung
widersprüchlicher Belege und zu ausdrücklich geforderten unterzeichneten
Entscheidungen. Die nativen Vergleichsartefakte bleiben unverändert an die oben
genannten Quellstände gebunden. Ein zusätzlicher rein lesender Replay prüft die
abgeleiteten Workflow-Schritte mit dem aktualisierten Code; er ersetzt keinen
neuen nativen Modelllauf.

## Vorgehen und Aussagegrenzen

Pro Stand wurden PROC-001, FIBF-001 und WQW-001 über die tatsächlichen Portfolio-
und Analyse-APIs angelegt, gespeichert und exportiert. Es gab je Fall eine
Anforderungsversion und einen beobachteten Suchabschnitt mit 16 Aufrufen. Die
Obergrenze war 64, automatische Fortsetzung war abgeschaltet. Budgets von 32 und
64 wurden nicht beobachtet und werden nicht hochgerechnet.

Die Anwendung verwendete ihren OpenAI-kompatiblen Adapter mit
`CUSTOM_OPENAI` / `assistant-path-review`. Zwei getrennte Assistant-Sitzungen
beantworteten ausschließlich die jeweils aktuellen tatsächlichen Requests.
Jede Antwort wurde vor atomarer Veröffentlichung gegen das vom Request gelieferte
Schema geprüft und an dessen UUID gebunden. Die Responder erhielten weder die
Orakel noch frühere Ergebnisse. Es gab **48 frische Antworten je Stand**, insgesamt
96, mit 96 erfolgreichen Zustellbelegen und ohne offene Requests im finalen Lauf.

Ein weiterer Assistant prüfte unveränderte Snapshot-Kopien unter den neutralen
Bezeichnungen A und B. Erst nach den Urteilen wurde die Zuordnung für diesen
Bericht aufgelöst: A ist der Kandidat, B die Baseline. Dies ist eine unabhängige
Assistant-Prüfung, keine menschliche Fachabnahme. Die schon vorhandenen
[Orakel](../reference-path-oracles/) blieben unverändert. Alle 24 Kriterien wurden
jeweils genau einmal beurteilt, mit 108 auflösbaren JSON-Pointern sowie exakten
Snapshot- und Orakel-Hashes.

Der bestehende `ReferenceBudgetCampaignTest` prüfte anschließend alle drei Paare
erfolgreich: gleiche Quellen, Kataloge, Provider, Modellbezeichnung, Analyse-
einstellungen, Umfang und Budgets; unterschiedliche tatsächlich ausgeführte
Snapshot-Identitäten; passende Job-, Antwort- und Zustellbelege. Der Prompt-
Fingerabdruck unterscheidet sich erwartungsgemäß durch die Änderung der Pfadsuche.
Die maschinenlesbaren Ergebnisse stehen unter [evaluations](evaluations/).

Es handelt sich um jeweils einen Lauf pro Fall und Stand. Die erzeugten Antworten
sind nicht deterministisch. Aus den Unterschieden folgt deshalb keine allgemeine
Erfolgsquote und keine isolierte kausale Wirkung jeder Codeänderung.

## Fachliche Ergebnisse

| Fall / Kriterium | Baseline | Kandidat | Beurteilung |
|---|---|---|---|
| PROC-AWARD | PARTIAL | PARTIAL | Im Kandidaten ist die Erstellung und Vorlage desselben Berichts verbunden; die dokumentierte Zuschlagsentscheidung fehlt weiterhin als Zustandsübergang. |
| PROC-RETURN | PARTIAL | MISSING | Die Baseline hat ein bedingtes Beziehungsfragment. Der Kandidat enthält nur Quellenbeiträge zur Rückgabe. Keiner besitzt den vollständigen Ausnahmeweg. |
| FIBF-ZAHLUNG | MISSING | MISSING | Lieferanteneingang, drei vorgangsidentische Eingaben, Validierung und positive Mittelrückmeldung erreichen keine modellierte Zahlungsanforderung. |
| FIBF-OHNE-MITTEL | MISSING | MISSING | Die Sperre bei fehlender Mittelrückmeldung ist nicht als prüfbare Wirkung auf dieselbe Rechnung modelliert. |
| WQW-RESULT | PARTIAL | PARTIAL | Eine Funktionszuordnung zum Datenzugriff ist belegt; die Auftragskennung wird nicht von dauerhafter Annahme bis zum berechtigten Ergebnisabruf nachgewiesen. |
| WQW-RESTART | MISSING | MISSING | Wiederfinden, Weiterverarbeiten und Vermeidung einer zweiten fachlichen Ergebniswirkung fehlen als eigener Verlauf. |

Damit beträgt die Abdeckung vollständig unterstützter Benchmarkpfade **0 von 2
je Fall und Stand**. Die sechs zusätzlichen FIBF-Einzelpflichten werden ebenfalls
einzeln bewertet: Nur die offene Kanalwahl ist in beiden Ständen `SUPPORTED`, die
fünf übrigen Pflichten sind `MISSING`. Insgesamt ergeben sich 2 `SUPPORTED`,
5 `PARTIAL` und 17 `MISSING`; kein Kriterium blieb ungeprüft. Ein ausschließlich
erhaltener Entscheidungsspielraum macht den Zahlungsprozess noch nicht zu einem
brauchbaren fachlichen Entwurf.

### Beschaffung: nachvollziehbarer Teilfortschritt

Der Kandidat führt einen bestätigten START-Übergang von `BP-1964` zu `IP-1158`
und einen bestätigten END-Übergang von `IP-1158` zu `BP-1101` zusammen. Akteur,
Bericht und Zwischenzustand passen zusammen: Die Begründung wird im Bericht
festgehalten, anschließend liegt derselbe Bericht der Leitung vor. Die gespeicherte
`connectedPath`-Auswahl ist `[1, 2]`. Der ursprüngliche unbestätigte Vorschlag wird
dadurch nicht nachträglich bestätigt.

Der zweite Übergang hat im Katalog weiterhin die Richtung
`BP-1101 CONSUMES IP-1158`. Die operative Übergaberichtung vom Bericht zum
verbrauchenden Prozess wird getrennt davon erfasst. Der Export dreht die
Katalogbeziehung nicht um. Genau ein Kandidatenrequest enthält die neue
`requiredBeforeBoundary`-Suche; die Baseline hat keinen solchen Request.

Ein weiterer, isolierter Endübergang erhält die Diagnose `MISSING_START`.
Weder der geschlossene Berichtsteilpfad noch der Name „Auftrag vergeben“ belegen
bereits die dokumentierte Entscheidung mit Zuschlagswirkung. Auch die Rückgabe
bei Ablehnung muss separat geprüft werden. Der in diesem Lauf schwächere
Rückgabenachweis wird nicht als Verbesserung dargestellt.

Nachweise: [Review des Kandidaten](reviews/candidate/PROC-001.json),
[Review der Baseline](reviews/baseline/PROC-001.json),
[gepaarte Auswertung](evaluations/paired-PROC-001.json).

### Finanzen: der wesentliche Prozess fehlt

Beide FIBF-Snapshots enthalten nur `BR-1001` als quellenbasierte Rollenzuordnung,
ohne Beziehung oder funktionalen Verlauf. Ein Rollenname und wiederholte
Anforderungssätze belegen weder den Dreiwegeabgleich noch Freigabe und Sperre.
Rechnung, genehmigte Bestellung und Wareneingangsnachweis müssen als verschiedene
Objekte desselben Vorgangs verbunden werden. Erst ihr erfolgreicher Abgleich und
die positive Mittelrückmeldung dürfen die Zahlungsanforderung ermöglichen.

Die Wahl zwischen manueller Anlieferung und Schnittstelle bleibt in den
Architekturfragen offen. Der exakte Offenheitssatz fehlt aber in beiden Läufen im
separaten `outcomeTrace.sourceDecisions`-Register. Deshalb meldet die automatische
Belegprüfung `expectedSourceDecisionRecorded=false`. Der Text wurde nicht
verloren; seine strukturierte Registrierung ist eine konkrete verbleibende Lücke.

Nachweise: [Review des Kandidaten](reviews/candidate/FIBF-001.json),
[Review der Baseline](reviews/baseline/FIBF-001.json),
[gepaarte Auswertung](evaluations/paired-FIBF-001.json).

### Asynchrone Verarbeitung: technische Zuordnung ohne vollständigen Ablauf

Beide WQW-Snapshots enthalten eine verifizierte `REALIZES`-Zuordnung zum
Datenzugriff. Die Baseline betont die Statusabfrage, der Kandidat den Bezug zum
berechtigten Eigentümer. Die bloße Aufnahme eines Warteschlangendienstes belegt
jedoch weder eine dauerhafte Annahme noch eine Übergabe an einen unabhängigen
Verarbeiter. Es fehlen insbesondere die durchgängige Auftragsidentität,
Wiederaufnahme nach Unterbrechung und die Verhinderung einer doppelten
fachlichen Ergebniswirkung bei erneuter Zustellung.

Nachweise: [Review des Kandidaten](reviews/candidate/WQW-001.json),
[Review der Baseline](reviews/baseline/WQW-001.json),
[gepaarte Auswertung](evaluations/paired-WQW-001.json).

## Beobachtete Zeiten

| Fall | Baseline bis zum gespeicherten Snapshot | Kandidat bis zum gespeicherten Snapshot | Frische Aufrufe je Stand |
|---|---:|---:|---:|
| PROC-001 | 227,884 s | 274,992 s | 16 |
| FIBF-001 | 175,207 s | 227,928 s | 16 |
| WQW-001 | 252,746 s | 276,972 s | 16 |

Die Zeiten schließen das Warten auf die interaktiven Assistant-Antworten ein.
Sie sind keine Messung der reinen Modellinferenz oder eines vLLM-Durchsatzes.
Ein Zeitpunkt bis zum ersten vollständigen Benchmarkpfad oder brauchbaren
Benchmarkentwurf ist in diesen Läufen nicht beobachtet; die entsprechenden
Felder bleiben `null`.

## Software- und Exportprüfung

### Architekturprüfung der Wiederverwendung

Die getrennte Codeprüfung bestätigt klare Zuständigkeiten: Die DSL schützt den
eingefrorenen Graphen, Versionsidentitäten und Aktualisierungen; der
Anwendungsservice rekonstruiert den Quellstand und prüft dessen Leseberechtigung
erneut; der Workspace-Editor verwaltet Revision, Befehlsidentität, Audit und
Rücknahme. Der Browser wählt und bestätigt eine Vorschau, liefert aber keine
autoritative Ersatzkopie des Quellgraphen. Erreichbarkeit des Quellcommits,
gerichtete Profilregeln, bestehende Ablehnungsentscheidungen und externe
Abhängigkeiten bleiben Bestandteil der Prüfung.

Die Codeprüfung führte zu folgenden Korrekturen:

1. **Regelentfernung nach Verlust des Quellzugriffs.** Die Oberfläche kann eine
   gespeicherte direkte Regel jetzt anhand ihrer Identität im aktuellen
   Zielinventar auswählen. Ein nicht mehr lesbarer Quellkatalog ist dafür nicht
   erforderlich. Geerbte Regeln bleiben ausgeschlossen; Organisation, Revision
   und Vorschau müssen weiterhin übereinstimmen. Der neue Fehlerfall wurde erst
   reproduziert und danach behoben; 33 betroffene Browser-/Kontexttests bestanden.
2. **Nachträglich unpassende Schnittstellenbindung.** Jede neue Instanz hält den
   erforderlichen Typ und eine gegebenenfalls vorgeschriebene Katalog-UUID als
   separaten Vertrag fest. Typ-/Identitätsabweichungen machen REQUIRE unerfüllt
   und blockieren Aktualisierung sowie erneute Übernahme desselben Quellstands.
   Lokale Titel und Beschreibungen bleiben unabhängig davon bearbeitbar. Auch
   mehrdeutige doppelte UUID-Felder können den Vertrag nicht erfüllen. Die finalen
   27 Domänen- und zwei Journaltests bestanden; die neuen Fehlerfälle wurden vor
   ihren jeweiligen Korrekturen als fehlschlagende Regressionen nachgewiesen.
3. **Gültige Organisationswurzel mit leerem Elternfeld.** Ein exakt leeres
   `parentId` wird wie im kanonischen Organisationsmodell als Wurzel behandelt.
   Dadurch bleiben Regeln einer solchen Organisation und ihrer Nachfahren
   anwendbar. Unbekannte Eltern, Leerzeichenwerte und Zyklen bleiben ungültig.
   Der neue Fehlerfall wurde reproduziert; alle 29 Baustein-Domänentests bestanden.
4. **Erreichbarkeit der Anleitung.** Die neue Anleitung ist im HelpController
   zugelassen und in den deutschen und englischen Inhaltsverzeichnissen benannt.
   Die Regression prüft beide tatsächlichen Hilfe-HTTP-Pfade; alle 20 Hilfetests
   bestanden.

Aus dem Vorgänger-PR wurden außerdem drei zusammengehörige Reviewkorrekturen
übernommen: Ein zu derselben Pflicht gehörender `CONFLICT` bleibt in der
Workflow-Projektion widersprüchlich. Eine ausdrücklich geforderte unterzeichnete
Entscheidung muss als Zustand derselben bestätigten Kette nachgewiesen werden;
ein unterschriebener Bericht oder eine vor einer weiteren Umwandlung vorhandene
Unterschrift reichen nicht aus. Adjektivische Formulierungen und Zeilenumbrüche
dürfen diese Bedingung nicht umgehen. Die finale Domänenprüfung bestand mit
294 Tests. Beim Aktualisieren derselben Arbeitsumgebung bleiben zudem noch
nicht gespeicherte Organisationspräferenzen samt Begründung erhalten; ein
Arbeitsumgebungswechsel setzt sie zurück und alte Annahmetoken bleiben ungültig.
Alle 39 Tests des betroffenen Browserablaufs bestanden.

Ältere Instanzmanifeste ohne Vertrag bleiben lesbar. Wenn sie Schnittstellen
binden, gelten sie als prüfbedürftig und benötigen eine geprüfte Ersetzung;
eine automatische Migration ist nicht implementiert. Die Prüfung leitet keinen
früheren Vertrag aus bereits veränderten Zielelementen ab. Die Befunde und ihre
Fix-Commits stehen in [implementation-review.json](implementation-review.json).
Die nachträgliche Prüfung in
[workflow-projection-replay.json](workflow-projection-replay.json) lädt alle sechs
ursprünglichen Register, validiert ihre genaue Quelle und berechnet ausschließlich
`workflowSteps` mit Implementierungsstand `7bf07909` neu. Alle sechs Projektionen
sind gegenüber der gespeicherten Fassung unverändert; Quellen, Zeugen, Pflichten
und Originaldateien blieben erhalten. Der ausführbare
[Replay-Quelltext](WorkflowProjectionReplay.java) und der SHA-256 der kompilierten
Ableitungsklasse liegen bei. Es wurden weder Modellaufrufe wiederholt noch
Artefakte nachträglich als verbesserte Modellantworten ausgegeben.

### Gezielte technische Prüfungen

Die ursprünglichen fokussierten Prüfungen sind in
[local-verification.json](local-verification.json) mit Log-Hashes und Ergebnissen
festgehalten:

- 20 integrierte Anwendungstests: 13 Service-, 6 Sicherheits- und ein nativer
  Browsertest mit tatsächlichen MVC-Endpunkten, Login/CSRF, Git und Editorjournal.
- 16 Baustein-Domänentests einschließlich unveränderlicher Versionsidentität.
- 58 Java-Prüfungen zur funktionalen Suche und Diagnose sowie 31 JavaScript-
  Verträge für deren Darstellung.
- 10 fokussierte Baustein-Browsertests und 82 API-, Workspace- und Sprachverträge.
- Ein weiterer fokussierter Lauf mit 36 Tests prüfte Domäne, aktive ADMBw-Regeln,
  genaue Sichtauswahl und persistiertes Journal. Diese überlappenden Prüfungen
  werden nicht zu einer vermeintlich eindeutigen Gesamtsumme addiert.

Der native Editorlauf belegt Installation einer ersten Version, explizite
Aktualisierung, Blockierung einer Aktualisierung nach lokaler Änderung und
Vorbereitung einer Veröffentlichung ohne automatische zentrale Publikation.
Repository-Mitgliedschaften wurden für diesen Browsertest kontrolliert
vorgegeben; HTTP, Sicherheitsfilter, semantische Verarbeitung und Persistenz waren
real. Der [Ergebnisdatensatz](editor/result.json) und der
[Screenshot](editor/building-block-browser.png) liegen bei.

Nach den jüngsten Reviewkorrekturen wurde die zusammengeführte Anwendung erneut
geprüft: **alle 40 Anwendungstests bestanden** – 13 Service-, 6 Sicherheits-,
20 Hilfe- und ein nativer Browsertest. Im selben Reaktorlauf bestanden zusätzlich
die sechs `WorkflowPathEvidenceTest`-Fälle. Der geprüfte Implementierungscommit
ist `7bf07909` (vollständige Identität im Prüfdatensatz). Der beigefügte
Editor-Ergebnisdatensatz und Screenshot stammen aus dieser integrierten Prüfung.
Die ursprünglichen nativen Referenzsnapshots wurden dabei nicht ersetzt.

Die anschließende vollständige CI auf PR-Head `26793a32` fand drei weitere
Probleme der Testeinbindung. Sie sind in [ci-follow-up.json](ci-follow-up.json)
mit den fehlgeschlagenen Jobs dokumentiert: Eine HTML-Sicherheitsassertion musste
auch gemischte Groß-/Kleinschreibung erkennen; das eigenständige Editor-Test-DOM
benötigte einen echten `EventTarget`; der neue Browsertest fehlte noch im zentralen
CI-Testkatalog. Die fokussierten Nachprüfungen bestanden mit 25, 24 beziehungsweise
11 Tests. Diese Korrekturen verändern ausschließlich Tests und deren Einbindung,
keine Produktionsklasse, Schutzschwelle oder Scannerregel. Die früheren
fehlgeschlagenen CI-Jobs werden nicht als grün gezählt; die vollständigen Gates
müssen auf dem korrigierten Head erneut bestehen.

Der nächste vollständige CI-Lauf auf `18cefa01` erreichte zwei weitere bisher
nicht ausgeführte Prüfstellen. Der Portfolio-Test erwartete noch den alten
Promptmarker `result-side-search-v1`, obwohl die Erweiterung der Rückwärtssuche
bewusst Version 2 verwendet. Die korrigierten vier Testfälle verlangen den neuen
Marker, schließen den alten aus und erhalten die historischen Recovery- und
Promptprüfungen. Der Fehler wurde vorher mit genau einem der vier Fälle
reproduziert.

Die Architekturprüfung meldete außerdem fünf gewachsene bestehende
Abhängigkeiten des Anwendungsteils zur Arbeitsumgebung. Diese Zugriffe wurden
einzeln geprüft: Sie lesen Berechtigungen, Repositoryzustand, ausgewählten
Kontext und Quellen; angenommene Änderungen laufen über `editor.execute`.
Der Journaltyp wird ausschließlich zur Übersetzung eines Revisionskonflikts
verwendet. Es wurden nur folgende geprüfte Baseline-Zahlen aktualisiert:

| Zielpaket von `com.taxonomy.composition.architecture` | Vorher | Jetzt |
|---|---:|---:|
| `com.taxonomy.editor` | 64 | 81 |
| `com.taxonomy.editor.persistence` | 3 | 4 |
| `com.taxonomy.workspace.model` | 13 | 17 |
| `com.taxonomy.workspace.repository` | 4 | 5 |
| `com.taxonomy.workspace.service` | 44 | 51 |

Ein neuer Architekturvertrag begrenzt die Bausteinklassen einschließlich ihrer
Request-/Receipt-Records auf 30 genaue Klassenpaare und 50 bestehende Aufrufe.
Er schließt direkte Persistenzzugriffe, Delegation an andere Composition-Services
und externe Feldänderungen aus. Für Quellen-, Inventar- und Vorschauzugriffe
prüft er zusätzlich transitiv, dass kein Editor-Schreibbefehl erreichbar ist.
Die Negativprobe fügte vorübergehend einen solchen indirekten Schreibpfad in
die Vorschau ein: Der allgemeine Paketvergleich blieb grün, der neue Vertrag
schlug gezielt fehl. Nach vollständigem Entfernen der Probe bestanden alle
**37 Architektur-Ratchet-Tests**. Auch diese Korrekturen verändern ausschließlich
Tests und die fünf begründeten Baseline-Einträge; Produktionscode und allgemeine
Qualitätsschwellen bleiben gleich.

Alle sechs nativen Aufzeichnungen und alle drei gepaarten Evaluatorläufe waren
technisch erfolgreich; ihre Log-Hashes und Ergebnisauszüge stehen in
[native-verification.json](native-verification.json). Jeder Stand lieferte pro
Fall zwölf Exportdateien. Die
[Exportprüfung](export-inspection.json) bestätigt für alle sechs Pakete den
vollständigen Anforderungstext in DOCX/PDF, passende Snapshot- und Quellidentitäten,
die unveränderten gerichteten CSV-Beziehungen, passende ArchiMate-Element- und
Beziehungszahlen und die Manifest-Hashes. Visio-Pakete sind lesbare ZIP/XML-
Container; die Übersichtsseiten enthalten jeweils zwei Anschlussdefinitionen
pro Beziehung.

Stichproben der PDF-Seiten und des mit LibreOffice gerenderten Beschaffungs-DOCX
wurden visuell geprüft. Titel, Quellen, Teilstatus und Beziehungslegenden sind
lesbar. Lange WQW-Knotentitel werden im kompakten Diagramm abgekürzt; die IDs und
ausführlichen Elementbeschreibungen bleiben erhalten. Nicht jede Seite wurde
einzeln visuell geprüft. Ein nativer Import in Microsoft Word, Microsoft Visio,
Archi oder Sparx EA wurde hier nicht durchgeführt; die Austauschmanifeste behalten
ihren experimentellen beziehungsweise nicht zertifizierten Status.

Ein früherer breiter lokaler Workspace-Lauf wurde nach 1.621 abgeschlossenen
Tests durch einen Prozessabbruch mit Exit 137 beendet. Er wird nicht als grüner
Gesamtlauf gezählt. Die erforderlichen vollständigen Integrationsgates bleiben
die aktuellen GitHub-Prüfungen. Auch vorhandene Deprecation-/Enforcer-Hinweise
werden nicht als warnungsfreier Build umgedeutet.

## Ausgeschlossene Einrichtungsversuche

Vor dem gepaarten Lauf mussten zwei Probleme des lokalen Versuchsharnesses
behoben werden:

1. Der anfängliche HTTP-Timeout von 30 Sekunden war für interaktive Antworten zu
   kurz. Der abgebrochene Versuch hatte sechs Requests, vier geschriebene Antworten
   und drei terminale Zustellbelege. Er wird nicht als vollständiger Lauf gezählt.
2. Nach Anhebung des Timeouts ersetzte eine Paketierung die noch von der laufenden
   Anwendung geladene JAR-Datei. Der Versuch hatte 32 Antworten; beim zweiten Fall
   schlug das Nachladen von `SourceQuoteIndex` fehl. Die eingefrorene Distribution
   beseitigt dieses Harness-Problem. Auch dieser Versuch ist vom Vergleich
   ausgeschlossen, einschließlich seines bereits fertiggestellten ersten Falls.

Für die finalen 96 Antworten wurden keine alten Antworten wiederverwendet oder
gespeicherte Resultate nachträglich repariert.

Die verfügbaren ursprünglichen Requests, Antworten, Zustellbelege und bereits
erzeugten Artefakte dieser abgebrochenen Versuche bleiben im separaten
[Archiv ausgeschlossener Versuche](excluded-harness-attempts.tar.xz) erhalten.
Das [zugehörige Manifest](excluded-harness-attempts.json) dokumentiert Grenzen,
Datei-Hashes und beobachtete Zustellzustände; fehlende terminale Belege werden
nicht als erfolgreiche oder definitiv fehlgeschlagene Zustellungen umgedeutet.

## Nächste fachliche Abnahmeschritte

1. **Beschaffung:** die dokumentierte Leitungsentscheidung als überprüfbaren
   Zustandswechsel und die bedingte Rückgabe desselben Berichts getrennt ergänzen.
   Empfehlung, Vorlage und Zuschlag dürfen ihre unterschiedlichen Wirkungen
   behalten.
2. **Finanzen:** konkrete Modelle für Rechnungseingang, drei vorgangsidentische
   Eingaben, Validierung, Mittelrückmeldung und Zahlungssperre bereitstellen und
   jede gerichtete Verbindung prüfen. Zusätzlich die ausdrücklich offene
   Kanalentscheidung im strukturierten Entscheidungsregister erhalten.
3. **Asynchrone Verarbeitung:** Annahmebestätigung, dauerhaften Zustand,
   Verarbeitungsübergabe und berechtigten Ergebnisabruf über dieselbe Kennung
   nachweisen; Unterbrechung und wiederholte Zustellung als eigene Gegenfälle
   ausführen.
4. **Wiederverwendete Bausteine:** neben Struktur und Herkunft weiterhin prüfen,
   ob Akteure, fachliche Objekte, Zustände, Bedingungen und Organisationskontext
   zum Zielvorhaben passen. `REQUIRE` bestätigt eine Installationsverpflichtung,
   keine automatische fachliche Erfüllung der gesamten Anforderung.

Die Kriterien werden vor einem weiteren Lauf festgelegt und bleiben auch bei
größerem Suchbudget bestehen. Eine spätere fachliche Freigabe benötigt die
entsprechenden Modellnachweise und die Beurteilung der verantwortlichen Fachseite.

## Evidenzdateien

| Datei | Inhalt |
|---|---|
| [baseline-native-evidence.tar.xz](baseline-native-evidence.tar.xz) | Drei ursprüngliche native Läufe, Exporte, alle 48 Requests/Antworten/Zustellbelege und die gebundenen unabhängigen Reviews. |
| [candidate-native-evidence.tar.xz](candidate-native-evidence.tar.xz) | Dieselbe vollständige Evidenz für den Kandidaten. |
| [baseline-manifest.json](baseline-manifest.json), [candidate-manifest.json](candidate-manifest.json) | Dateigrößen und SHA-256-Werte der jeweils 263 archivierten Dateien. |
| [reviews](reviews/) | Die sechs unabhängigen Urteile als direkt lesbare JSON-Dateien. |
| [evaluations](evaluations/) | Die drei validierten, gepaarten Budget- und Herkunftsauswertungen. |
| [export-inspection.json](export-inspection.json) | Format-, Quellen-, Identitäts- und Graphprüfungen samt Export-Hashes. |
| [workflow-projection-replay.json](workflow-projection-replay.json), [WorkflowProjectionReplay.java](WorkflowProjectionReplay.java) | Rein lesende Neuberechnung der sechs gespeicherten Workflow-Projektionen nach den fachlichen Reviewkorrekturen, mit Quellen-, Snapshot- und Klassen-Hashes. |
| [implementation-review.json](implementation-review.json), [local-verification.json](local-verification.json), [ci-follow-up.json](ci-follow-up.json) | Konkrete Codebefunde, Korrektur-Commits, fokussierte Prüfergebnisse und nachgewiesene CI-Nacharbeiten. |

SHA-256 der Archive:

```text
4a6cc8ffb3c3c2db217fffd5a37a3c706a1b2947f6bbaff6b983cd40add28408  baseline-native-evidence.tar.xz
ad4617cc7f7d0ea11d14dbe639bb56ca76c0c04a9cca57bceed8811151c5fc68  candidate-native-evidence.tar.xz
3fa10e7543f88c8442d3bf046633d1798202efda0fe3fc92434c8d60eb39f0a0  excluded-harness-attempts.tar.xz
```
