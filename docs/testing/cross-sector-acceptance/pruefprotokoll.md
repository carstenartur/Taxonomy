# Fachprüfung von Retoure und Prüfungsamt am 6. Dezember 2026

Die zwei synthetischen Anforderungen wurden über die reguläre Portfolio-API in getrennten Projekten angelegt und analysiert. In jedem ersten gespeicherten Entwurf blieb die Wahl des Übertragungswegs sichtbar. Die Zuordnung einer Teilgutschrift zur richtigen Retourenposition und die Freigabe einer Prüfungskennnummer erst nach dem Endentscheid waren an diesem Prüfpunkt fachlich offen.

## Erster gespeicherter Stand

| Kriterium | RET-001 · Fachgroßhandel | PRUEF-001 · Landesprüfungsamt |
|---|---:|---:|
| Zeit seit Zulassung bis zum beobachteten Snapshot | 54,887 s | 26,866 s |
| Quellen geprüft / angeboten | 10 / 48 | 10 / 48 |
| Relationsaufrufe · Quelle enthalten, frisch ausgeliefert | 6 · 6 | 6 · 6 |
| Journalversuche / abgeschlossene Aufrufe | 7 / 6 | 7 / 6 |
| Abgeschlossene Suchaufgaben / geplant | 20 / 96 | 20 / 96 |
| Architekturelemente / Beziehungen | 0 / 0 | 0 / 0 |
| Gestützte Kriterien aus sechs Einzelpflichten einschließlich offener Entscheidung | 1 / 6 | 1 / 6 |
| Gestützte Pfade aus Haupt- und Ausnahmefall | 0 / 2 | 0 / 2 |

In beiden ersten Snapshots meldete die Relationsprüfung `SOURCE_LIMIT` mit 38 ungeprüften Quellen. Das separate Feld `stopReason` war leer. Der Job hatte Status `PARTIAL` und bot eine Fortsetzung an. Die vorab zugelassenen Grenzen lagen bei zwölf Aufrufen pro Abschnitt und 48 insgesamt. Es wurden jeweils sechs tatsächlich verbraucht. Die geschützten Architekturendpunkte lieferten für den leeren Entwurf HTTP 409 mit `SNAPSHOT_ARCHITECTURE_EMPTY`. Die Entscheidungsberichte in JSON, HTML und Word waren abrufbar.

**Retoure.** Alle zehn geprüften Katalogstellen hatten leere Beitragslisten. Die Ablehnungen zeigten unter anderem, warum ein Asset-Tracking-System den Bezug zwischen Retouren- und Auftragsposition nicht belegt. Das Verbot einer zweiten Gutschrift wurde als Quellpflicht mit Status `OPEN` und ohne zugeordneten Zeugen erhalten. Im Entwurf fehlen Belege für Positionsbezug, getrennte Mengenmeldung, Teilgutschrift, vollständige Ablehnung und Wiederholungssperre. Der bestätigte Einzelbefund ist die ursprüngliche Entscheidung „Der Übertragungsweg zur Buchhaltung ist noch offen.“ mit UTF-16-Positionen 517 bis 568 (Ende exklusiv).

**Prüfungsamt.** Alle zehn Katalogprüfungen verwarfen die angebotene Zuordnung. Der Punktebereich von null bis zehn wurde in einer Ablehnungsbegründung zutreffend zitiert. Die sperrende Bedingung zur Namenszuordnung stand als offene Quellpflicht ohne Zeugen im Register. Für zwei unabhängige Bewertungen, Ganzzahlgrenzen, den Gleichheitszweig, die Entscheidung bei Abweichung und die spätere Zuordnung zum Namen fehlte eine belegte Realisierung. Die offene Frage „Wie der Ausschuss die abweichenden Bewertungen erhält, ist noch offen.“ stand an den korrekten Positionen 579 bis 649.

Die eigenständige Prüfung bewertete jede Pflicht mit positivem Beispielsfall und Gegenbeispiel. `MISSING` beschreibt den gespeicherten **Entwurf** an der jeweiligen Beobachtungsgrenze. Der vollständig erhaltene Originaltext und begründete Kandidatenabsagen bleiben für den Fachprüfer nutzbar. An den ersten beiden Ständen enthielt der Entwurf weder einen unterstützten Pflichtpfad noch eine gegenteilige fachliche Festlegung. Die Prüfprotokolle verweisen für jedes Urteil auf die inspizierten nativen JSON-Felder.

## Befund nach den Fortsetzungen

| Letzter gespeicherter Stand | RET-001 · Teilgutschrift | PRUEF-001 · Prüfungsentscheidung |
|---|---:|---:|
| Kumulative Relationsaufrufe / zugelassene Obergrenze | 46 / 48 | 32 / 48 |
| Quellen mit abgeschlossener Prüfung / angeboten | 42 / 48 | 47 / 48 |
| Suchaufgaben erledigt / ungeklärt / ausstehend | 80 / 4 / 12 | 90 / 4 / 2 |
| Architekturelemente / verifizierte Beziehungen | 1 / 0 | 0 / 0 |
| Einzelpflichten gestützt / teilweise / fehlend | 1 / 2 / 3 | 1 / 0 / 5 |
| Hauptpfad / Ausnahmepfad | teilweise / fehlend | fehlend / fehlend |
| Brauchbarer Gesamtentwurf nach unabhängiger Prüfung | nein | nein |

**Retoure.** Ab 18 kumulativen Aufrufen skizziert das Informationsprodukt `IP-1302 Incoming Logistics Reports` die geprüfte Retourenposition und den getrennten Eingang der angenommenen und abgelehnten Stückzahlen bei der Buchhaltung. Ab 42 Aufrufen ermittelt `BP-1017 Acquire Data` die ursprüngliche Auftragsposition. Sein belegter Ausgangszustand hält diese für die Zuordnung bereit. Ein zweiter Beitrag beschreibt den Empfang der Prüfmengen. Die gerichteten Übergaben, die Buchung der Teilgutschrift beim richtigen Kunden, die vollständige Ablehnung und die Sperre gegen die zweite Gutschrift bleiben offen. Die Architekturansicht zeigt genau ein auf einer Quellaussage beruhendes Element. Die vollständige Kernkette ist auch im PDF nicht belegt. [Geprüfte Architektur-PDF](beispiele/RET-001-architektur.pdf) · [Empfangsprüfung der Architekturdateien](architektur-empfang.json)

Der letzte Retouren-Snapshot `2cb6a52e-927b-4509-aff4-1e565964c0eb` wurde nach 237,152 Sekunden beobachtet. Der Anbieter lieferte im Zeitfenster 46 frisch beantwortete Anfragen mit dieser Anforderung. Das Journal zählte 54 Versuche und 45 abgeschlossene Aufrufe. Eine frühere, getrennte Retourenreihe hatte nach dem zweiten Snapshot während des dritten Abschnitts die Serververbindung verloren. Ihr verloren gegangener Abschnitt fließt in keine Zahl dieser frischen Wiederholung ein.

**Prüfungsamt.** Nach 24 Aufrufen stand die mögliche Rolle einer Büroanwendung bei Übergabe der abweichenden Bewertungen als offene Architekturfrage im Snapshot. Später kam eine Frage zur Referenzdatenanwendung für die Namenszuordnung hinzu. Beide benennen das richtige fachliche Problem, erbringen aber keinen Umsetzungsbeleg. Der letzte Snapshot `72405302-2676-4d99-b272-27cc82e7ce29` enthält zwei ungeklärte Quellenbefunde, null Elemente und null Beziehungen. Das Journal zählte 37 Versuche und 29 abgeschlossene Aufrufe. Es gab 32 frisch ausgelieferte Anfragen im ursprünglichen und den beiden weiteren Beobachtungsfenstern zusammen.

Die ersten vier Abschnitte desselben Prüfungsamt-Auftrags wurden als zusammenhängende Reihe gemessen (122,024 Sekunden bis zum vierten Snapshot). Nach einer Bedienpause wurden dessen gespeicherte Kennung und Version weiterverwendet. Die Abschnitte fünf und sechs benötigten ab ihrem jeweiligen Fortsetzungsaufruf 32,139 und 9,555 Sekunden. Die beiden Zeiten sind getrennt im Archiv ausgewiesen.

Die Anwendung lief in den beiden vollständigen Fortsetzungsversuchen mit einem Java-Heap von höchstens 780 MiB. Sie behielt bei Speicherdruck den erreichten Stand. Der letzte Snapshot meldete jeweils `MEMORY_PRESSURE`, und das Journal enthielt einen Anbieteraufruf mit ungewissem Ausgang (`OUTCOME_UNCERTAIN`). Der native Fortsetzungsendpunkt meldete `PAUSED` und `available=false`. Eine reine Budgeterhöhung löst diesen technischen Zustand nicht. Unabhängig davon fehlen die genannten fachlichen Übergaben. Weder mehr Modellbudget allein noch ein technisch ausführbarer Export belegt ihre Realisierung.

## Wiederaufnahme der beiden gespeicherten Stände

Die reguläre Projektseite bot für beide früheren Speicherstopps eine Prüfung des Fragenjournals an. Der Wiederanlauf verwendete eine separate Kopie derselben HSQL-Dateidatenbank, die zuvor eingesetzte Distribution mit dem aktualisierten Portfolio-Modul und die Projektoberfläche aus dem geänderten Quellstand. Für die erneute Ausführung standen höchstens 1.100 MiB Java-Heap zur Verfügung. Die ursprünglichen Stopps traten mit 780 MiB auf.

| Beobachtung im Chromium-Jobcenter | RET-001 | PRUEF-001 |
|---|---|---|
| Fachlich bereits gespeicherte Ausgangs-ID | `2cb6a52e-927b-4509-aff4-1e565964c0eb` | `72405302-2676-4d99-b272-27cc82e7ce29` |
| Auswahl im Journal | Eine ungewisse Modellfrage ausdrücklich wiederholen | Eine ungewisse Modellfrage ausdrücklich überspringen |
| Auftragsversuch · Journalrevision vorher → nachher | 5 → 6 · 169 → 182 | 6 → 7 · 124 → 127 |
| Neue Relationsaufrufe · Gesamtverbrauch | 2 · 48/48 | 0 · 32/48 |
| Neuer Snapshot | `aeb55f8d-bf25-4fdd-afc5-0b11b254b247` | `088501d5-6676-4571-bc77-e9c2a4aac526` |
| Auftrag · Journal | `PARTIAL` · `STOPPED` | `PARTIAL` · `COMPLETED_WITH_GAPS` |
| Architekturelemente / gerichtete Beziehungen | 1 / 0 | 0 / 0 |

Beide Prüfungen begannen ohne vorausgewählte Frage. Der Browser zeigte beim Prüfungsamt auch zwei offene Fachfragen an. Erst die Auswahl schaltete die Entscheidung frei. Jeder Klick erzeugte genau einen Wiederaufnahmebefehl mit HTTP 202. Die Anwendung verwendete jeweils dasselbe Journal. Der erneute Abruf des ursprünglichen Snapshots lieferte in beiden Fällen bytegleiche HTTP-Antworten. Chromium meldete keine JavaScript-Fehler.

Für die Retoure beantwortete ein Assistent die zwei neu eingegangenen Anfragen über den OpenAI-kompatiblen Endpunkt. Eine betraf die Aufnahme des Katalogelements *Architecture Description*, die andere die Suche nach einer Anwendung für die Mengenmeldung. Beide Antworten verwarfen fachfremde Kandidaten. Der Suchbericht führt verbleibende Budgetgrenzen und unterbrochene Suchaufgaben. Beim Prüfungsamt blieb die übersprungene Frage im Journal offen und als übersprungen erkennbar. Die Wiederaufnahme belegt die Behandlung einer technischen Unterbrechung. Die Gesamtentwürfe haben weiterhin die oben ausgewiesenen fachlichen Lücken. Eine End-to-End-Lastmessung unter 780 MiB steht aus.

## Entscheidung für den Einsatz

Für einen begleiteten Pilotversuch kann der Fachbereich Originalstellen, offene Fragen und gespeicherte Ergebnisse nachvollziehen. Für einen produktiven Ablauf zur Gutschrift oder Prüfungsentscheidung bleiben die fachlichen Muss-Kriterien offen. Vor einem neuen Versuch Fachrollen, benötigte Informationsobjekte und gerichtete Übergaben im vorgesehenen Katalog prüfen. Anschließend einen weiteren, bisher unbenutzten Fall aus demselben Fachbereich mit vorab festgelegten Kriterien ausführen.

Der Pilot sollte die tatsächlich vorgesehene Modellanbindung, Datenklasse und gleichzeitige Nutzung einschließen. Die Speichergrenzen der beiden Reihen und die erhaltenen Teilstände sind Vergleichspunkte für eine Lastprobe mit vereinbarten Zielwerten. Der PDF-Export zum letzten Retourenstand enthält Text und ist visuell lesbar. Dem Dokument fehlen Struktur-Tags. Falls die Organisation barrierefreie PDF-Dateien verlangt, ist diese Ausgabe für den Zweck offen. [Geprüftes Architektur-PDF](beispiele/RET-001-architektur.pdf) · [Empfangsprüfung](architektur-empfang.json) · [Abnahme je Organisation](../../de/DEPLOYMENT_CHECKLIST.md)

## Aufbau und Vergleich

Beide Fälle liefen mit Java 25, einem eingefrorenen Katalog, den Bereichen BP, IP und UA und bis zu 48 Kandidaten. Katalogfragmente waren ausgeschaltet. Ein separater Assistent beantwortete die tatsächlich eingehenden OpenAI-kompatiblen Anfragen, jeweils ohne Prüforacle. Das verwendete Anbieterkennzeichen war `independent-pilot-qa`. Die unabhängige assistierte Fachprüfung verglich die gespeicherten Resultate anschließend mit den vorab festgelegten Regeln. Die Zeiten enthalten diese interaktive Antwortstrecke und deren Wartezeit. Eine Fachabnahme durch einen Fachgroßhandel oder ein Landesprüfungsamt steht aus.

Die Basisdistribution stammt aus Commit `97c5a2d2c66d1ba178e4621fcff0f0fdbbc5c137` (SHA-256 des Haupt-JARs `b5b4414cf3606db66ec78acc437f1182bd405a04f22247ad38e09e3647dd6c43`). Für den Kandidaten wurden die beiden geänderten Domänenklassen samt verschachtelten Klassen gegen genau diese Distribution kompiliert. Im eingebetteten Domänen-JAR änderten sich die Bytes von `DeferredDesignChoice.class` und `RequirementOutcomeTrace.class`. Der zur Prüfung gestartete Kandidat hat SHA-256 `b42c54e4517897ef54400c76400875aeddda1094decf6ee7b9a9d1387d640c35`. Alle Features und das Plugin hatten dieselben Prüfsummen wie die Basis.

Im separaten Retourenlauf auf der Basisdistribution fehlte die offene Transportwahl in `/analysis/requirementEvidence/outcomeTrace/sourceDecisions` (Snapshot `4dbfbb25-8c1e-4ca2-ac4f-09962ec00331`, SHA-256 `7fa38c1d536152628f1c6d95cf22d0615bb1b1cde1cc31d167348d5e9838fdf2`). Der erste Kandidatenlauf bewahrte sie mit exaktem Wortlaut. Beide Entwürfe blieben an diesem Punkt leer. Die Gegenprobe an den gepackten Domänenklassen ergab darüber hinaus, dass „Der Kanal zum Hafen ist noch offen.“ nur auf dem Ausgangsstand als offene Entwurfsentscheidung erschien. Nach den nativen Läufen kam eine zusätzliche Regression für die Wörter Übertragungskanal, Datenkanal und Informationskanal hinzu. Der Java-Test prüft ihre exakten Textspannen und die Hafen-Gegenprobe gemeinsam.

## Übergabe und Wiederherstellung

Die Berichtskontrolle öffnete die gespeicherten Berichte im Browser und las die native Word-Datei. Das Übergabeprotokoll enthält die verwendeten Dokumente, Auflösungen, Befunde und Prüfsummen. Für die späteren Laufreihen war zusätzlich die korrigierte Architekturerweiterung geladen (SHA-256 `028105ce97889529461a31b95b1482fb04c593328903d8b2d13fd06aa7c07d9f`), bei identischem Haupt-JAR. [Übergabeprotokoll](handoff-evidence.json)

Der gesonderte HSQL-Wiederherstellungstest umfasste 53 Dateien mit 192.073.748 Bytes. Zwei Starts des wiederhergestellten Ziels prüften Suche, Projekt, Versionen, Git und Rückgängig/Wiederholen. Die Quelldateien stimmten bytegenau überein. Lokale Zielwerte für Wiederanlaufzeit und maximalen Datenverlust benötigen eine Messung auf der jeweiligen Betriebsumgebung.

Zwei weitere Spring-Integrationstests mit HSQLDB legten gleich benannte Vorgänge in zwei Repositories und zwei Branches an. Sie überprüften getrennte Versionen, Aufträge und Arbeitseinträge sowie die Ablehnung bereichsfremder Zugriffe mit demselben technischen Testnutzer. Für zwei reale Organisationen bleibt die Prüfung mit getrennten Identitäten im jeweiligen Anmeldedienst offen. [Betriebsnachweis](betriebsnachweis.json)

## Belege nachprüfen

Die Archive enthalten die unveränderten nativen Snapshots, Zeitbeobachtungen, Fortsetzungsantworten, die verfügbaren unabhängigen Einzelurteile mit JSON-Pointern und die auf dem vollständigen Laufbestand erzeugten Auswertungen. Jeder enthaltene JSON-Beleg ist im Archiv unter `SHA256.json` verzeichnet. Job- und Relay-Rohdaten mit technischen Konten- bzw. Anfragedaten blieben beim Lauf. Die Auswertung hat die zugehörigen Originalhashes und ausgelieferten Antworten vor der Veröffentlichung geprüft. [Nachweispaket Retoure](RET-001.tar.xz) · [Nachweispaket Prüfungsamt](PRUEF-001.tar.xz)

| Archiv | Bytes | SHA-256 |
|---|---:|---|
| RET-001.tar.xz | 636.052 | `de0011eb68184ba8b0480909437659b32559eacd65087fd0ee39cc290267b665` |
| PRUEF-001.tar.xz | 804.816 | `6728ead6361df1e80d485fd1192c9696aecb708107a61e97d111481d8ecb3e5c` |

Von der Repositorywurzel aus lässt sich die fachliche Auswertung der Retourenserie erneut erzeugen. Der Test prüft alle vorhandenen Einzelurteile gegen die tatsächlichen Snapshotbytes, Quellrevision, erwartete offene Entscheidung und exakte Prüforacle-Datei.

```sh
evidence_dir=$(mktemp -d)
tar -xf docs/testing/cross-sector-acceptance/RET-001.tar.xz -C "$evidence_dir"
./mvnw -pl taxonomy-app -am test -Dtest=ReferenceBudgetCampaignTest \
  -Dsurefire.failIfNoSpecifiedTests=false -Dmaven.build.cache.enabled=false \
  "-Dtaxonomy.reference.series=$evidence_dir/fortsetzung/V1" \
  "-Dtaxonomy.reference.oracle=$PWD/docs/testing/reference-path-oracles/RET-001.json" \
  "-Dtaxonomy.reference.output=$evidence_dir/fachpruefung.json"
```

Für PRUEF-001 gibt es zusätzlich `fortsetzung/abschnitt-5` und `fortsetzung/abschnitt-6` als eigenständige Messfenster. Die jeweils enthaltene `followup-observation.json` ist die originale Fortsetzungsbeobachtung. Die `observation.json` kombiniert ihre Zeitangaben mit dem Quellhash und den Zählern desselben Snapshots im vom Auswerter erwarteten Format. Ohne individuelles Fachurteil bleibt `functionalReview` im jeweiligen Zwischenstand leer. Die maschinelle Prüfung der Quellentscheidung läuft für jeden gespeicherten Stand. Die beiden Word-Berichte zeigen die fachlichen Ausgangsstände. [Entscheidungsbericht Retoure](beispiele/RET-001-entscheidungsbericht.docx) · [Entscheidungsbericht Prüfungsamt](beispiele/PRUEF-001-entscheidungsbericht.docx)
