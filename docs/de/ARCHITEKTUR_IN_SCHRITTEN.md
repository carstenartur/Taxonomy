# Mit einem kleinen Sprachmodell zur prüfbaren Architektur

Bearbeiten Sie zwei Anforderungen an einen Notbetrieb nacheinander. Stellen Sie bei jedem Vorschlag drei Fragen. Welche Textstelle trägt ihn? Welcher vorhandene Dienst kommt infrage? Welche Entscheidungen hängen von diesem Dienst ab?

## 1. Vorhandene Lösungen suchen

Wählen Sie Architektur und Arbeitsbranch. Bei einem neuen Vorhaben können Sie mit einer [versionierten Organisationsvorlage](../features/architecture-presets-de.md) starten. Vergleichen Sie auf der Kommandozeile mit `preview` einen konkreten Git-Stand mit Ihren lokalen Anpassungen. Klären Sie Konflikte vor `apply` und versionieren Sie Modell und Lockdatei zusammen.

Bei einer bestehenden Architektur wählen Sie im **Architekturauftrag** die **Zielorganisation**. Unter **Bevorzugte lokale Bausteine** können Sie auf einen vorhandenen Dienst verweisen. Die nächstgelegene passende Regel der [Organisationshierarchie](ORGANISATIONSBEZOGENE_BAUSTEINE.md) hat Vorrang. Prüfen Sie bei gleichnamigen Diensten die Elementkennung.

Geben Sie beim Anlegen einer Anforderung folgenden Text ein und wählen Sie **Text prüfen**.

> Im Notbetrieb müssen berechtigte Nutzer eine neue Sitzung starten können. Der Identitätsdienst fällt aus. Für die Anmeldung sind digitale Zertifikate erforderlich.

Die [Eingangsprüfung](PROJECT_REQUIREMENT_PORTFOLIO.md#requirement-intake) vergleicht aktuelle Anforderungen des gewählten Projekts. Ohne Projektauswahl kommen auch Elemente und akzeptierte gerichtete Beziehungen aus lesbaren zentralen Architekturen infrage. Prüfen Sie Quelle und Version. Mit `LINK` verwenden Sie den Wortlaut weiter, mit `CHANGE` legen Sie eine neue Version an und mit `NEW` eine eigene Anforderung.

Die Prüfung lässt höchstens 32 Kandidaten mit zusammen 200.000 Textzeichen zu. Bei begrenzter Abdeckung sucht sie in den berücksichtigten Projekten zusätzlich nach dem exakten Text-Hash und einem Suchwort im Titel. Ein wortgleicher Treffer ist auch ohne Anbieter erkennbar. Bei Platzmangel können ein Element und eine akzeptierte Beziehung anhand gemeinsamer Wörter nachrücken. `PARTIAL` lässt weitere Treffer offen. Eine entzogene Anbieterfreigabe stoppt die weitere Übergabe.

## 2. Den Katalog eingrenzen

Wählen Sie unter **Analyse** Nutzeranwendungen (UA) und Kerndienste (CR), für Abläufe auch Geschäftsprozesse (BP) und Informationsprodukte (IP). Aktivieren Sie **Wiederverwendbare C3-Teilarchitekturen prüfen**. Die strikte ADMBw-Vorgabe unterdrückt diese Vorschläge.

Die [535 vorbereiteten Beziehungen](KATALOGVORBEREITUNG.md) stehen bei passendem Standardkatalog ohne Modellzugang bereit. Beide Endpunkte müssen im gewählten Umfang liegen. Öffnen Sie die Begründung und prüfen Sie die Anwendungsbedingungen.

Die **hybride Katalogsuche** kombiniert Worttreffer und semantische Ähnlichkeit. Stellen Sie das [mehrsprachige ONNX-Modell](../testing/local-onnx-multilingual-retrieval.md) lokal bereit. Aktivieren Sie es mit `TAXONOMY_EMBEDDING_ENABLED=true` und geben Sie über `TAXONOMY_EMBEDDING_MODEL_DIR` das Modellverzeichnis an. `TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD=false` verhindert Laufzeitdownloads. Prüfen Sie die Anzeige des Suchverfahrens. Bis die Vektoren bereit sind, bleibt die Vorschau lexikalisch. Die Eingangsprüfung aus Schritt 1 hat eine eigene Vorauswahl.

## 3. Gemeinsame Dienste prüfen

Geben Sie im selben Architekturstand die zweite Anforderung ein.

> Wir brauchen Teamchat und gemeinsame Dokumente mit Zugriffsprüfung. Berechtigte Benutzer müssen Nachrichten austauschen können. Berechtigte Benutzer müssen das gemeinsame Dokument lesen und Änderungen speichern. Für alle Anwendungen sind DNS und Datenhaltung erforderlich.

Klicken Sie auf die Rollen für Nachrichtenaustausch und Dokumente. Die Vorschau sollte jeweils den Satz mit der geforderten Handlung markieren. Probieren Sie mit der Bausteinausgabe `c3-fragments-v7` die folgenden Varianten aus.

| Prüffall | Erwartung | Gegenprobe |
|---|---|---|
| Anmeldung bei Ausfall | Taxonomy kann den Zertifikatsdienst `CR-1021` vorschlagen. | Ersetzen Sie den letzten Satz der ersten Anforderung durch „Die Anmeldung muss ohne digitale Zertifikate funktionieren.“ Die Begründung für diesen Dienst entfällt. |
| Geschützte Zusammenarbeit | Die systemweite Vorgabe erlaubt Vorschläge für DNS `CR-1080` und Datenhaltung `CR-1075`. | Die Angabe „Für die Anmeldung ist DNS erforderlich.“ reicht für die Zusammenarbeit nicht aus. Prüfen Sie auch Ausnahmen für den Notbetrieb. |
| Vertrauen und Startreihenfolge | Ersetzen Sie den Zertifikatssatz durch „Vertrauensdienste und Startvoraussetzungen sind systemweit erforderlich.“ | Erwarten Sie Rückfragen zum Vertrauensanker und zur Startreihenfolge. Die Zertifikatstechnik bleibt offen. |

Beim Zugang können auch ausdrücklich verlangte Datenhaltung, DNS und Zeitsynchronisation hinzukommen. Prüfen Sie, wie jeder Dienst bei Ausfall der primären Infrastruktur erreichbar bleibt.

## 4. Die Analyse in Schritten prüfen

Starten Sie die Kandidatenanalyse mit Beziehungen und Architektursicht.

1. **Funktion belegen.** Fehlt ein vom Modell genanntes Zitat im Original, kann das Modell beim vorgesehenen Korrekturversuch für diesen einen Kandidaten eine nummerierte Originalpassage auswählen. Das gilt bei aktuellen Standardvorlagen für 129 bis 4.096 Zeichen, 2 bis 16 eindeutige Passagen und ausreichend Platz in der Anfrage. Taxonomy setzt den Originalwortlaut ein und verwirft unbekannte Nummern. Prüfen Sie, ob der Beleg die Funktion tatsächlich verlangt.
2. **Beziehung begründen.** Auch eine unvollständige Analyse kann technische Vorschläge enthalten. Für eine vorbereitete Verbindung müssen beide freigegebenen Katalogelemente im selben vorgeschlagenen Baustein belegt sein. Profil, Projektentscheidungen und Platzgrenzen gelten weiterhin. Fragen Sie bei `CR-1060 DEPENDS_ON CR-1080`, ob der Nachrichtendienst zur Zustellung Domänennamen auflösen muss. Bei festen IP-Adressen entfällt diese Begründung.
3. **Lücken klären.** Prüfen Sie gesondert, wer was an wen übergibt. Wählen Sie unter **Analysen** das gespeicherte Ergebnis und **Analysefragen beantworten…**. Analysieren Sie eine geänderte Textversion erneut.

### Typische Fehlinterpretationen erkennen

- „Der Entwurf muss den Freigabeweg darstellen.“ beschreibt eine Dokumentationspflicht. Der Entwurf erteilt keine Freigabe. Bei eindeutigen deutschen und englischen Formulierungen hält Taxonomy solche vom Modell erfundenen Arbeitsschritte und ihre Übergaben zurück. Fehlt der Akteur in der Modellantwort, prüft Taxonomy, ob der Satz nur eine eindeutige Dokumentationspflicht enthält. Prüfen Sie bei gemischten Aussagen die ausführende Rolle gesondert. Nach einem verworfenen Dokumentationsschritt bleibt die Passage offen, auch wenn sie eine zweite, gültige Tätigkeit enthält. Erst eine erneute Prüfung der Dokumentationspflicht kann sie abschließen.
- Die Aussage „Für alle Anwendungen des Archivs ist DNS erforderlich.“ gilt für das Archiv. Die Zusammenarbeit erbt nur eindeutig übergreifend geforderte Dienste. Bei unklarer Formulierung können Sie den betroffenen Dienst und den gewünschten Geltungsbereich in einer eigenen Anforderung präzisieren.
- Bei strukturierter Ausgabe gibt Taxonomy dem Modell die gültigen Nummern der aktuellen Textstellen vor. Je Antwort sind bis zu 16 Schritte, 16 Übergaben und 16 Rückfragen möglich. Bei langen Texten kann das Ausgabelimit schon vorher erreicht sein. Prüfen Sie dann die noch offenen Textstellen.
- In der Kandidatenprüfung steht die Auswahl fest. Ist ein Ziel zu allgemein, soll das Modell eine Rückfrage stellen. Die aktuelle Standardvorlage bietet hier keinen Abstieg zu weiteren Unterknoten an. Die reguläre Baumsuche kann weiterhin verfeinern. Für bestehende Prüfstände und eigene Vorlagen gilt das jeweils gespeicherte Protokoll.

Öffnen Sie für einen Vergleich mit den neuen Regeln eine neue Analyse. Ein gespeicherter Stand behält seine ursprünglichen Entscheidungen. Ein Status `PARTIAL` kann trotz vollständiger Textbelege auf offene fachliche Fragen oder nicht geprüfte Beziehungen hinweisen.

## 5. Änderungen am Modell nachvollziehen

1. Wählen Sie unter **Realisierung prüfen** das beitragende Projekt und die benötigten Architekturabhängigkeiten. Eine Bausteinzuordnung muss für genau diese Anforderung bestätigt sein. Abgelehnte Zuordnungen bleiben in der Historie. Ältere manuell angelegte Zuordnungen können ohne Prüfstatus zulässig sein.
2. Begründen Sie die Entscheidung und wählen Sie **Vorschau** und **Geprüfte Änderung übernehmen**. Kontrollieren Sie den Status **In Git gespeichert**. Bei einer Beziehung gehören beide Endpunkte zum Nachweis.
3. Ändern Sie auf einem Testbranch ein gemeinsam verwendetes Element und vergleichen Sie den neuen Stand mit dem [früheren Checkpoint](PROJECT_PORTFOLIO_GIT_COLLABORATION.md). Erwarten Sie **Prüfung erforderlich** bei betroffenen Entscheidungen. Kontrollieren Sie auch eine unbeteiligte Anforderung. Taxonomy kann nur dokumentierte Abhängigkeiten nachverfolgen.
4. Das [GitHub-Prüfpaket](../features/github-review.md) erzeugen Sie lokal mit `prepare`. `check` gleicht es mit dem aktuellen Stand ab. Erstellen Sie es nach einer Änderung des Checkpoints neu. Erst `publish` veröffentlicht es. Eine Freigabe auf GitHub ändert das Modell nicht.
5. Übertragen Sie den gewünschten Commit über den **Versionsverlauf**. Prüfen Sie beim [Cherry-Pick](GIT_INTEGRATION.md#cherry-pick) Zielbranch, Änderungen und Konflikte vor der Bestätigung. Kontrollieren Sie anschließend den neuen Commit im Zielbranch.

## 6. Ein stärkeres Modell fair vergleichen

Verwenden Sie dieselben Texte, Gegenproben, Git- und Katalogstände, Suchverfahren, Vorlagen und Grenzen. Legen Sie die erwarteten Belege und zulässigen Beziehungen vorab getrennt fest.

- Führen Sie den ersten Lauf mit dem kleinen Modell aus. Für den zweiten können Sie das [lokale Assistant-Relay](../dev/assistant-completion-relay.md) mit `CUSTOM_OPENAI` verwenden. Starten Sie beide Läufe ohne Mock oder Replay in getrennten Verzeichnissen. Das Relay speichert vollständige Anfragen und Antworten. Verwenden Sie nur dafür freigegebene Daten.
- Lassen Sie eine unabhängige Assistenz jede Anfrage neu beantworten, ohne Kenntnis der Sollwerte. Prüfen Sie die Zustellbelege und die Annahme der Antworten durch Taxonomy. Kennzeichnen Sie diesen Lauf als Assistenzsitzung. Das Relay selbst betreibt kein vLLM-Modell.
- Vergleichen Sie belegte Treffer unter den ersten drei Vorschlägen, Fehlvorschläge bei Gegenproben und offen gebliebene Fälle. Der [Vergleichsleitfaden](../dev/INTAKE_BENCHMARK.md) bietet einen Pilotlauf mit fünf Fällen, den englischen Korpus mit 50 Fällen und neun separate Änderungsfälle. Prüfen Sie die fachliche Qualität des Gesamtmodells separat.
