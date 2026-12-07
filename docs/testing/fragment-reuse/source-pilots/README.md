# Quellenbasierte Architekturbausteine im Referenztest

Am 6. Dezember 2026 lieferte die lokale Vorschau bei acht fachlich positiven Kurzfällen mit Quellenbausteinen alle 16 vorab festgelegten C3-Zieltreffer. Der Stand von [PR #1662](https://github.com/carstenartur/Taxonomy/pull/1662) und der Vergleich mit erweitertem Wortschatz erreichten jeweils zwölf. Alle vier zusätzlichen Treffer betrafen deutschsprachige Eingaben. Für zwei unvollständige Anforderungen zeigte die Vorschau offene Rollen. Die vier fachfremden Kontrollen lösten keinen Bausteinvorschlag aus. Die zusätzliche Prüfung erhöhte in diesem Lauf die warme p95-Latenz gegenüber #1662 um 0,953063 ms. [Messwerte pro Fall und Vergleichsarm](comparison.json)

[Architekturvergleich mit sechs geöffneten Ansichten, Originalexporten und geprüften Quellen je Element](export-formats/README.md)

## Versuchsaufbau

| Vergleichsarm | Implementierung und Konfiguration | Sichtbare Solltreffer | Positive Fälle mit allen Soll-IDs | Warme p50 | Warme p95 |
|---|---|---:|---:|---:|---:|
| Ausgangsstand | PR #1662 bei Commit `988eace7bd2ea31efcb3394b869430690021e032`, vorhandene v2-Bausteine aktiviert | 12/16 | 4/8 | 1,774822 ms | 4,803760 ms |
| Wortschatz | Neuer Stand mit erweitertem DE/EN-Katalogwortschatz, Bausteine für Anfrage und Modellscope deaktiviert | 12/16 | 4/8 | 1,796394 ms | 4,295032 ms |
| Quellenbausteine | Neuer Stand mit demselben Wortschatz und aktivierten v3-Bausteinen | 16/16 | 8/8 | 2,203202 ms | 5,756823 ms |

In allen drei Armen lief `PreviewRequirementUseCase.preview` im gewöhnlichen Java-Vorschaupfad mit den Wurzeln BP, IP, BR und CR im Standardprofil. Aus der ausgelieferten zweisprachigen Mappe und der gespeicherten Hierarchie wurde vor der Messschleife ein Snapshot erstellt. Die Arbeitsbereichsauflösung und die Bereitstellung des archivierten Snapshots erfolgten über Testobjekte. Pro Arm wurden alle 14 Fälle fünfmal aufgewärmt und anschließend zwanzigmal gemessen. Die Perzentile beziehen sich auf die gemeinsamen 280 Beobachtungen je Arm. Der Test speichert die Fallbefunde der letzten Runde. Einzelne Falllatenzen lassen sich aus den gespeicherten Daten nicht rekonstruieren. [Messcode](../../../../taxonomy-analysis/src/test/java/com/taxonomy/analysis/relations/SourceFragmentComparisonTest.java)

Zwei Katalogdateien haben unterschiedliche Aufgaben. Die hochgeladene englische Arbeitsmappe ist bytegleich mit der englischen Projektressource. Die Vorschauvergleiche verwendeten in allen Armen die zweisprachige Arbeitsmappe. [Inventar und Zuordnungsnachweise](workbook-crosswalk.json)

| Arbeitsmappe | SHA-256 |
|---|---|
| Englische Ausgabe, Quelleninventar | `6b19743eff1487a76ea3e5b788d90831ba1705da31790cf58f2d69a979b14130` |
| Zweisprachige Ausgabe, Vorschauvergleich | `000b695bcd09a2ec7aff889cf62b2f83929861a3f147eaa3c2b60e2bf77b7f9d` |

## Befunde der 14 Fälle

Ein Solltreffer zählt, wenn die vorab angegebene C3-ID in der ausgegebenen Liste der Architekturkandidaten vorkommt. Die Kandidatenzahl umfasst alle von der Vorschau als Architekturkandidaten ausgewiesenen Elemente, einschließlich weiterer Treffer. Bei offenen Fällen und Kontrollen war keine Soll-ID festgelegt. Zahlen mit Schrägstrich stehen in der Reihenfolge Ausgangsstand / Wortschatz / Quellenbausteine. Status und Bindungen in der letzten Spalte stammen aus dem Quellenarm. [Wortlaut und erwartete IDs](../../../../taxonomy-analysis/src/test/resources/fragment-review/cases.json)

| Fall | Erwarteter Sachverhalt | Solltreffer in der Vorschau | Kandidaten insgesamt | Quellenarm |
|---|---|---:|---:|---|
| ARCH-DE | Übergabe mit Metadaten und Archivarin | 0 / 0 / 1 | 41 / 41 / 42 | Vorgeschlagen. CR-1004 und die ausdrücklich genannte Rolle BR-1292 gebunden |
| ARCH-EN | Übergabe mit Metadaten durch einen Custodian | 1 / 1 / 1 | 48 / 48 / 48 | Vorgeschlagen. CR-1004 gebunden |
| PROC-DE | Bewertung, Bericht und Zuschlagsentscheidung | 2 / 2 / 3 | 42 / 42 / 42 | Vorgeschlagen. Der generische Bewertungsbericht IP-1158 kommt hinzu |
| PROC-EN | Bewertung, Bericht und Genehmigung | 3 / 3 / 3 | 48 / 48 / 48 | Vorgeschlagen. BP-1964, BP-1101, IP-1158 gebunden |
| DATA-DE | Datensätze über Metadaten auffinden | 1 / 1 / 2 | 48 / 48 / 48 | Vorgeschlagen. CR-1100 kommt zu CR-1141 hinzu |
| DATA-EN | Autorisierte Suche im Datenkatalog | 2 / 2 / 2 | 48 / 48 / 48 | Vorgeschlagen. CR-1100 und CR-1141 gebunden |
| ACCESS-DE | Attributentscheidung und Durchsetzung | 1 / 1 / 2 | 48 / 48 / 48 | Vorgeschlagen. CR-1114 kommt zu CR-1113 hinzu |
| ACCESS-EN | Entscheidung und Durchsetzung im Fachverfahren | 2 / 2 / 2 | 48 / 48 / 48 | Vorgeschlagen. CR-1113 und CR-1114 gebunden |
| ARCH-OPEN | Übergabe ohne Angaben zu Metadaten | — | 38 / 38 / 38 | Unvollständig. CR-1004 gebunden |
| PROC-OPEN | Bewertung und Empfehlung ohne Zuschlagsentscheidung | — | 26 / 26 / 26 | Unvollständig. BP-1964 gebunden |
| BACKUP | Befristete Datensicherung zur Wiederherstellung | — | 30 / 30 / 30 | Kein Bausteinvorschlag |
| EXERCISE | Auswertungsbericht nach einer Übung | — | 46 / 46 / 46 | Kein Vergabevorschlag. IP-1938 bleibt als fachlich passender Suchtreffer sichtbar |
| BOOKS | Buchsuche im Lesesaal | — | 8 / 8 / 8 | Kein Datenkatalogvorschlag |
| ATTRIBUTE-LIST | Farbe und Abmessungen im Inventarexport | — | 48 / 48 / 48 | Kein Vorschlag zur Zugriffsentscheidung |

Die Ziel-IDs wurden vor dem Vergleich festgelegt. Während der Entwicklung wurden die deutschen Wortgrenzen und die englische Zuschlagsformulierung anhand dieser Fälle korrigiert. Die 14 Kurztexte dienen als Regressionstest. Die Zielabdeckung stieg von 75 auf 100 Prozent. Die Gesamtzahl der ausgegebenen Kandidaten über die 14 Fälle stieg von 567 auf 568. Die Vorschau gewinnt in drei der vier verbesserten Fälle einen Solltreffer bei unveränderter Listengröße. Ein Treffer belegt seine Sichtbarkeit. Für die Qualität aller übrigen Kandidaten, die Rangfolge, bislang unbekannte Domänen und eine unabhängige Nutzerbewertung fehlen in dieser Fallserie Referenzurteile.

## Abnahme der beiden längeren Fachfälle

| Anforderung | Fachlich im Entwurf und in den Ergebnisdateien zu prüfen | Gegenprobe und offene Entscheidung |
|---|---|---|
| [ARCH-001](ARCH-001.txt) | Abgebende Registratur und Archivarin sind unterscheidbar. Das übermittelte Paket enthält Bauakten und Metadaten. Die Archivarin kontrolliert die Pflichtfelder und weist ein Paket ohne Aktenzeichen zurück. Die Registratur behält das Original. Nach bestätigter Annahme bildet das Archiv das Archivpaket. | Ein lediglich übermitteltes Paket bleibt offen. Ein zurückgewiesenes Paket darf kein Archivpaket erzeugen. Das Speicherformat bleibt offen. Die Quellenregel zur Erhaltung von Kopien vor ausdrücklicher Annahme erhält eine eigene Fundstelle. |
| [PROC-001](PROC-001.txt) | Angebotsaufforderung und Zuschlagskriterien, Bewertung durch das Gremium, Bericht, Empfehlung sowie Entscheidung durch die Leitung sind nachvollziehbar. Eine abgelehnte Empfehlung führt zur Überarbeitung beim Gremium. | Eine bloße Empfehlung erteilt keinen Zuschlag. Der generische Bewertungsbericht IP-1158 trägt den C3-Status `draft`. Der Übungsbericht IP-1938 gehört nicht in diesen Vergabefall. Zuständigkeiten und offene örtliche Wertgrenzen bleiben als Projektentscheidungen erkennbar. |

Für beide Fälle wird die Originalanforderung von Aussagen aus einer externen Quelle unterscheidbar ausgewiesen. Fachlich hergeleitete Modellkanten behalten ihren Vorschlagsstatus. In einem strikt eingestellten ADMBw-Profil gelten die dort zugelassenen Element- und Beziehungstypen einschließlich ihrer Richtung. Eine Sachprüfung in einem Standardprofil belegt keine ADMBw-Abnahme. Die qualifizierten Austauschmodelle und die Berichtsdarstellung besitzen eigene Nachweise. [Archi 5.12 in Deutsch und Englisch](../source-models/archi-results.json) · [Archi 5.11 mit pixelgleichen Ansichten](../source-models/archi-5.11-results.json) · [Berichtsprüfung für HTML, Word und PDF](report-qa/report-checks.json)

## Gespeicherte Projektentwürfe aus dem HTTP-Lauf

Die beiden Langtexte liefen auf der paketierten Spring-Boot-Anwendung mit dem Standardprofil. Pro Auftrag entstand ein eigenes Projekt mit unverändertem Quelltext. Der Test speicherte Auftrag, Analyse-Snapshot und Berichte über die reguläre HTTP-API. Der OpenAI-kompatible Endpunkt lieferte frische, auf den einzelnen Request bezogene Assistentenantworten. Alle Arme nutzten maximal acht Relationsaufrufe und 48 Architekturknoten. Die tatsächliche Kohorte umfasste jeweils 32 C3-Kandidaten. Im Archivversuch waren CR und BR zugelassen, im Vergabeversuch BP und IP. Der Schalter galt auf demselben Implementierungsstand. [Snapshot-Auszüge, Herkunft der Modellantworten und Nachweise pro Export](native-sessions.json)

| Auftrag und maximaler Java-Heap | Bausteine | Aufrufe | Laufzeit bis zur Momentaufnahme | Gespeicherte Elemente | Separat geprüfte Beziehungsvorschläge |
|---|---|---:|---:|---:|---:|
| Archiv, 640 MiB | an | 8 | 69,540 s | 1 | 0 |
| Archiv, 640 MiB | aus | 4 | 22,859 s | 0 | 0 |
| Vergabe, 640 MiB | aus | 8 | 51,066 s | 1 | 0 |
| Vergabe, 640 MiB | an | 1 | 14,904 s, Abbruch durch Speicherschutz | 0 | 0 |
| Vergabe, frische JVM, 960 MiB | an | 8 | 71,333 s | 4 | 2 |
| Vergabe, dieselbe JVM, 960 MiB | aus | 8 | 39,223 s | 1 | 0 |

**Archiv.** Mit dem Baustein enthielt der Entwurf die mit einer Originalpassage begründete Archivrolle BR-1292. Alle vier externen Fundstellen waren im gespeicherten Belegregister und als Links im Word-Export vorhanden. Die Anforderung nennt die Rückweisung bei fehlendem Aktenzeichen und lässt das Speicherformat offen. Für die Übergabe und die anschließende Annahme entstand innerhalb des Aufrufbudgets keine bestätigte Projektkante.

**Vergabe.** Im vollständig ausgeführten Vergleichspaar mit je acht Aufrufen enthielt der Entwurf mit Baustein die Lieferantenauswahl BP-1964, den Zuschlag BP-1101 und den Bewertungsbericht IP-1158. Beide Entwürfe enthielten zusätzlich den breiteren Kandidaten IP-2070 *Financial Support Reports*. Mit Baustein entstanden zwei separat am Anforderungstext geprüfte Vorschläge. Die Lieferantenauswahl erzeugt den Bewertungsbericht (`PRODUCES`), die Zuschlagsentscheidung verwendet ihn (`CONSUMES`). Beide Beziehungen haben den Status `PROPOSED`. Der Rücklauf des Berichts bei Ablehnung ist als Modellkante weiterhin offen. Die örtlichen Wertgrenzen blieben im Original ausdrücklich offen. Die erste Fassung der Belegansicht erkannte diese deutsche Pluralform nicht als eigene Entscheidung. Die Regression für Version 8 prüft die exakte Fundstelle und geschlossene Gegenbeispiele in beiden Sprachen.

Alle sechs Aufträge speicherten den Status `PARTIAL`. Die erste Vergaberunde unter Speicherdruck ist separat aufgeführt. Der Wiederholungslauf kehrte die Reihenfolge der Arme um und verwendete Serial GC. Die nachgewiesenen Beziehungen kommen aus den einzelnen Prüfungen am Projekttext. In diesen sechs Läufen erreichte keine externe Quellenaussage den Modellprompt unter dem üblichen Größenlimit. Das Belegregister und die Berichte enthalten die zur jeweiligen Musteredition gehörenden Fundstellen. Die Beobachtungen erlauben keine Aussagen zur Laufzeit eines bestimmten produktiven Modellanbieters, zum Tokenverbrauch oder zur menschlichen Freigabezeit.

Ein gesonderter Kapazitätstest der abschließend paketierten Anwendung erlaubte 65.536 Zeichen und zwei Modellaufrufe. Der erste Vergabeprompt enthielt beide anwendbaren Fundstellen des Beschaffungshandbuchs (§§ 12.2 und 12.8 sowie § 14.1) und die örtliche Prüffrage. Der zweite Aufruf prüfte eine Gegenstelle für den Bewertungsbericht. Im v8-Register stand die örtliche Entscheidung mit dem Originalwortlaut „Die örtlichen Wertgrenzen bleiben offen.“ samt Fundstelle. Der gesonderte Auftrag ist in `capacityProbe` protokolliert. Er dient der Funktionsprüfung.

Zum Wiederholen die [native Versuchsanleitung](../../reference-architecture-playbook.md) mit `NativeReferencePortfolioSessionTest` verwenden. Für jeden Arm einen neuen Ausgabeordner wählen. Den Fall mit `-Dtaxonomy.reference.case=ARCH-001` oder `PROC-001` und den Originaltext mit `-Dtaxonomy.reference.source=/absoluter/pfad/zum/Fall.txt` vorgeben. Für das Archiv `-Dtaxonomy.reference.roots=CR,BR`, für die Vergabe `-Dtaxonomy.reference.roots=BP,IP` setzen. Jeweils `-Dtaxonomy.reference.singleVersion=true`, `-Dtaxonomy.reference.candidateReview=true` und für die beiden Arme `-Dtaxonomy.reference.architectureFragments=true` bzw. `false` verwenden. Die Serverwerte `taxonomy.analysis.relations.hierarchical.max-calls` und `max-total-calls` lagen bei 8, `auto-continue` war deaktiviert.

## Zeitmessung bis zum prüfbaren Entwurf

| Zeitabschnitt | Messgrenze | Nachweis in diesem Vergleich |
|---|---|---|
| Kaltstart | Prozessstart mit dokumentiertem Cachezustand bis zur ersten nutzbaren Vorschau, inklusive Katalogbereitstellung | Außerhalb der Messschleife |
| Warme Vorschau | Eintritt in `preview(request)` bis Rückgabe des DTO im bereits laufenden Prozess | p50 und p95 oben, ohne HTTP-Übertragung, Browserdarstellung oder Serialisierung |
| Modell und Gesamtlauf | Modellanforderungen und Antworten protokollieren. Laufzeit bis zur überarbeiteten Anforderung, zum Entwurf und den erzeugten Dateien separat erfassen | Die Vergleichsarme rufen kein Sprachmodell auf. Ein durch Taxonomy angebundener eigener OpenAI-kompatibler Testendpunkt gehört zum gesonderten End-to-End-Lauf |
| Menschliche Prüfung | Vom Öffnen des Entwurfs bis zur dokumentierten fachlichen Freigabe einschließlich Korrekturen | Eine unabhängige menschliche Prüfung wurde nicht gestoppt |

Der Quellenarm war im vorliegenden Vorgang um 0,428380 ms im Median und um 0,953063 ms am 95. Perzentil langsamer als der Ausgangsstand. Der Gewinn lag in der Abdeckung und in der Erkennung fachlicher Lücken. Je Arm liegt ein Lauf mit fester Fallreihenfolge vor. Eine Aussage über die Arbeitszeit bis zur freigegebenen Architektur benötigt eigene gemessene End-to-End- und Prüfzeiten. Für einen belastbaren Latenzvergleich sind mehrere wechselnd angeordnete Läufe auf derselben Hardware erforderlich.

## Laufzeit beim Übernehmen der Kataloghinweise in die tiefe Analyse

Die Analyse schlägt fachliche Hinweise für ihre zugelassenen Codes im vorbereiteten Index nach. Der Ausgangsstand durchlief dafür die gesamte Kataloghierarchie. Für dieselben 48 Codes lieferten beide Stände die fünf ursprünglichen Notizen. Die neue Fassung ergänzte den Hinweis zur Zuschlagsentscheidung bei BP-1101. Der Median der mittleren Nachschlagezeit je Aufruf sank von 65,804 auf 2,241 µs. Das 95. Perzentil der Batchmittel betrug 118,297 bzw. 3,691 µs. Gemessen wurden je Stand 50 Gruppen à 100 Aufrufe nach zehn Aufwärmgruppen. Beim erstmaligen Öffnen des archivierten Katalogs einschließlich Indexaufbau lag die Einzelbeobachtung bei 3,316 bzw. 2,816 s. Pro Stand wurde ein eigener JVM-Prozess gestartet. Diese Einzelbeobachtung erlaubt keine Schätzung der typischen Kaltstartzeit. [Messdaten und zurückgegebene Hinweise](scope-notes-comparison.json)

Zum Wiederholen im unten angelegten Worktree zusätzlich `CatalogueScopeNotesMeasurementTest.java` aus demselben Testverzeichnis kopieren. In jedem Checkout `./mvnw -pl taxonomy-analysis -am test -Dtest=CatalogueScopeNotesMeasurementTest -Dsurefire.failIfNoSpecifiedTests=false -DscopeNotesMeasurementFile=/absoluter/pfad/ergebnis.json` mit eigenem Ausgabepfad ausführen.

## Lokal reproduzieren

Die Befehle sind für Bash, Git und JDK 25 mit dem Maven Wrapper ausgelegt. Sie verwenden ein temporäres Arbeitsverzeichnis und den lokalen Maven-Cache. Die Messfixture wird in den separaten Worktree von #1662 kopiert. Dort wird ausschließlich der Zugriff des Tests auf die bestehende Snapshot-Fixture von `private` auf Paketsichtbarkeit erweitert. Die Produktklassen bleiben auf dem Vergleichscommit. Auf dem aktuellen Checkout stehen dieselben Testeingaben für den Wortschatz- und Quellenarm bereit.

```bash
set -euo pipefail
repo=$(git rev-parse --show-toplevel)
runs=$(mktemp -d)
baseline=$runs/baseline-worktree
comparison_commit=988eace7bd2ea31efcb3394b869430690021e032
if ! git -C "$repo" cat-file -e "$comparison_commit^{commit}" 2>/dev/null; then
  git -C "$repo" fetch origin refs/pull/1662/head
fi
git -C "$repo" worktree add --detach "$baseline" "$comparison_commit"

test_dir=taxonomy-analysis/src/test/java/com/taxonomy/analysis/relations
case_dir=taxonomy-analysis/src/test/resources/fragment-review
mkdir -p "$baseline/$case_dir"
cp "$repo/$case_dir/cases.json" "$baseline/$case_dir/"
cp "$repo/$test_dir/SourceFragmentComparisonTest.java" "$baseline/$test_dir/"
sed -i 's/private static CatalogueSnapshotService archive()/static CatalogueSnapshotService archive()/' \
  "$baseline/$test_dir/AdministrativeFragmentFactorialTest.java"

measure() {
  local checkout=$1 arm=$2
  ( cd "$checkout"
    ./mvnw -B -ntp -pl taxonomy-analysis -am \
      -Dtest=SourceFragmentComparisonTest -Dsurefire.failIfNoSpecifiedTests=false \
      "-DfragmentComparisonArm=$arm" "-DfragmentComparisonFile=$runs/$arm.json" test
  )
}
measure "$baseline" baseline
measure "$repo" vocabulary
measure "$repo" source
printf 'Ergebnisse und Vorschau-Nutzdaten: %s\n' "$runs"
```

Jeder Lauf schreibt die Perzentile, die Rohbefunde pro Fall und eine zweite Datei mit den Vorschau-Nutzdaten. Das eingecheckte [Vergleichsprotokoll](comparison.json) ordnet die drei Messreihen anhand der Fall-ID zusammen und enthält die SHA-256-Werte der ursprünglichen Messdateien. Laufzeiten variieren mit Maschine und JVM. Ergänzungen an Erkennungsregeln und Quelltexten können spätere Fallbefunde verändern.
