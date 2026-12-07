# Wiederverwendbare C3-Teilarchitekturen prüfen

Die optionale Vorschau prüft Anforderungstext gegen den [versionierten Musterkatalog](../../../taxonomy-knowledge/src/main/resources/catalogue/fragments/c3-fragments-v3.json). Ein Treffer benennt Textstellen und passende C3-Kandidaten. Die tiefe Analyse entscheidet anhand der Quellen, welche Elemente und gerichteten Beziehungen sie begründen kann. Eine fachliche Abnahme prüft anschließend, ob der Entwurf Haupt- und Ausnahmewege tatsächlich erklärt.

| Muster | Welche Aussage lässt sich prüfen? |
|---|---|
| [Antrag, Prüfung und Entscheidung](../../../taxonomy-app/src/main/resources/static/architecture-fragments/c3-fragments-v2/APPLICATION_DECISION.xml) | Liegen ein Antrag, seine Prüfung und die Entscheidung im beschriebenen Verfahren vor? Ein ausdrücklich widerrufener Schritt verhindert die Aktivierung. |
| [Nachweisabruf und Zuordnung](../../../taxonomy-app/src/main/resources/static/architecture-fragments/c3-fragments-v2/EVIDENCE_ASSIGNMENT.xml) | Wird ein Nachweis angefordert oder abgerufen und einem konkreten Vorgang zugeordnet? |
| [Angebot an die Warteliste](../../../taxonomy-app/src/main/resources/static/architecture-fragments/c3-fragments-v2/WAITLIST_OFFER.xml) | Erhält die nächste berechtigte Person eine frei gewordene Ressource angeboten? Angaben zur Annahmefrist und zum Zustellweg bleiben an den Wortlaut gebunden. |
| [Verbindliche Ressourcenbuchung](../../../taxonomy-app/src/main/resources/static/architecture-fragments/c3-fragments-v2/RESOURCE_BOOKING.xml) | Enthält der örtliche Textzusammenhang eine Ressource, einen Kalender und eine verbindliche Buchung? Eine bloße Kalenderansicht oder unverbindliche Option reicht dafür nicht aus. |
| [Archivübernahme](../../../taxonomy-app/src/main/resources/static/architecture-fragments/c3-fragments-v3/ARCHIVE_TRANSFER.xml) | Wer übergibt Inhalt und Metadaten, wer bestätigt die Annahme und was geschieht bei unvollständiger Lieferung? |
| [Angebotsbewertung und Zuschlag](../../../taxonomy-app/src/main/resources/static/architecture-fragments/c3-fragments-v3/PROCUREMENT_AWARD.xml) | Welche Kriterien und welcher Bewertungsbericht begründen die Empfehlung? Wer entscheidet über den Zuschlag? |
| [Datenkatalog](../../../taxonomy-app/src/main/resources/static/architecture-fragments/c3-fragments-v3/DATA_CATALOGUE.xml) | Wie lassen sich registrierte Datensätze über Metadaten auffinden und wer darf ihren Inhalt lesen? |
| [Attributbasierte Zugriffsentscheidung](../../../taxonomy-app/src/main/resources/static/architecture-fragments/c3-fragments-v3/ATTRIBUTE_ACCESS_DECISION.xml) | Welche Attribute werden ausgewertet und wo wird die Entscheidung durchgesetzt? |

Die vier bisherigen Muster öffnen eigenständige ArchiMate-3.1-Referenzmodelle. Jedes enthält vier editierbare Elemente, drei oder vier gerichtete Beziehungen, eine beschriftete Sicht und eigene, über Downloads stabile Kennungen. In einer vorgeschlagenen Teilarchitektur ist dieselbe XML-Datei direkt über **Editierbares Referenzmodell herunterladen** erreichbar. Für die Übernahme in Taxonomy den ArchiMate-Integrationsimport im gewünschten Arbeitsbereich öffnen, die Änderungen in der Vorschau prüfen und gezielt übernehmen. Der Download allein verändert das Projekt nicht. Das Referenzmodell zur Warteliste endet beispielsweise beim Angebot. Ob und wie daraus eine verbindliche Buchung entsteht, ist am Projekttext zu klären.

Für Enterprise Architect 17.2 beschreibt Sparx den Befehl **Specialize → Technologies → ArchiMate → Import Model Exchange File**. Für die Abnahme in der Zielinstallation nach dem Import Beziehungen, Richtung, Beschriftung und Geometrie prüfen. Die vier Dateien bestanden die Prüfung gegen das mitgelieferte ArchiMate-3.1-Diagrammschema und den Lese-/Schreibdurchlauf des Taxonomy-Integrationscodecs. [Importanleitung des Herstellers](https://sparxsystems.com/enterprise_architect_user_guide/17.2/modeling_languages/imparchmeff.html)

Jede Edition legt pro Muster die erforderlichen und optionalen Rollen, den Suchbereich im Text sowie die C3-Kennungen und UUIDs fest. Sie ist für die im Katalog benannten Arbeitsmappen bestimmt. Der Server bereitet die Suchausdrücke einmal vor und verwendet bei einer Anfrage dieselben Rollenbefunde für die Kandidatenauswahl und ihre Darstellung. Ausgewählte Taxonomiebereiche, die gebundene Katalogfassung und die strikte ADMBw-Vorgabe gelten auch für die Vorschläge. Gespeicherte Pläne bewahren ihre Edition und ihren damaligen Befund.

### Ein weiteres Muster beitragen

1. Mit dem Fachbereich einen wiederkehrenden Ablauf auswählen. An zwei unterschiedlich formulierten Originalen festhalten, welche Aussagen für einen Treffer erforderlich sind, welche optional sind und welche Aussage eine Rücknahme auslöst. Einen fachfremden Text als Gegenprobe zurückhalten.
2. Eine neue Edition des JSON-Katalogs anlegen. Pro Muster eine Ankerrolle, das Satzfenster und die deutsch- und englischsprachigen Suchausdrücke angeben. Die passenden C3-Elemente in den zugelassenen Arbeitsmappen nachschlagen und ihre Codes und UUIDs an die jeweiligen Rollen binden.
3. Die neue Edition und ihre Kennungen in [ArchitectureFragmentMatch](../../../taxonomy-domain/src/main/java/com/taxonomy/dto/ArchitectureFragmentMatch.java) versionieren. Die deutschen und englischen Oberflächentexte für das Muster und seine Rollen ergänzen. Eine bereits gespeicherte Edition muss sich mit ihrer ursprünglichen Begründung wieder öffnen lassen.
4. Mit dem echten C3-Katalog den aktiven Treffer, eine Rücknahme und eine unvollständige Beschreibung prüfen. In der Vorschau die Fundstellen bis zum Wortlaut verfolgen. Erst der gespeicherte Entwurf und die unabhängige Fachprüfung zeigen, ob ein Muster auch die Übergaben und Ausnahmen besser abdeckt. [Tests mit Katalog und Vorschau](../../../taxonomy-analysis/src/test/java/com/taxonomy/analysis/relations/AdministrativeFragmentFactorialTest.java)

## Quellenbasierte Muster

Die Edition v3 ergänzt externe Fundstellen mit Ausgabe und Abschnitt, vorgeschlagene Abnahmeprüfungen und offene Projektfragen. In der Vorschau lässt sich der Rollenbefund im Originaltext öffnen. Kandidaten aus dem Entwurfsbestand führen ihren Katalogstatus mit. Die Analyse übergibt passende Hinweise bei verfügbarem Promptbudget an die fachliche Prüfung. Gespeicherte Ergebnisse behalten die Edition und den damaligen Quellenstand. Die vier bestehenden v2-Modelle bleiben unter ihren bisherigen Adressen verfügbar.

Der [Vergleich der Quellenbausteine](source-pilots/README.md) beschreibt die getrennten Messungen für Kandidatenauswahl, Projektbeleg und tatsächlich bestätigten Ablauf.

## Geschwindigkeit und Genauigkeit der Vorschau

Gemessen wurde die lokale lexikalische Vorschau mit der vollständigen zweisprachigen C3-Arbeitsmappe und sechs Kontrolltexten. Vier Java-25-Prozesse wechselten die Reihenfolge zwischen den Ausgangs- und Kandidatenständen. Nach 30 Aufwärmdurchgängen wurden je Prozess 50 Durchgänge pro Text gemessen. Für jeden Stand liegen 600 Beobachtungen vor. Der Median sank von 1,981 auf 1,243 ms, das 95. Perzentil von 3,885 auf 2,298 ms. In beiden Varianten war der Katalog bereits geladen. Modellserver, HTTP, Browser und Datenbank sind in diesen Zeiten nicht enthalten. [Messreihen und Bedingungen](preview-timings.json)

Im Kontrollkorpus wurden die bestätigten Buchungen auf Deutsch und Englisch erkannt. Das unverbindliche Angebot blieb unvollständig. Einen widerrufenen Schritt hatte die Ausgangsfassung noch vorgeschlagen. Der neue Stand schloss ihn aus. Beim Satz mit dem getrennten Verb „ruft … ab“ erkannte der neue Stand den Abruf eines Nachweises. Der fachfremde Kontrolltext ergab weiter keinen Vorschlag. Im Chromium-Vergleich ließ sich der Beleg direkt im Text markieren. Die bestätigte Buchung bot das passende Referenzmodell zum Download an, die zurückgenommene Buchung blendete ihn aus. [Bildvergleich und geprüfte Download-Prüfsumme](booking-preview/README.md)

## Fachlicher Ertrag im Kameraverleih

Im vorab bewerteten Fall MED-004 erzeugte der erste native Stand ein Element zum Einweisungsnachweis, null Beziehungen und keinen vollständigen Haupt- oder Ausnahmeweg. Beim Wechsel der Musteredition blieben alle 48 zugelassenen Kandidaten und ihre Reihenfolge gleich. Der nach der Auswertung korrigierte Bericht nennt den ausdrücklich offenen Übermittlungsweg mit exakter Fundstelle. In einem gesonderten Durchlauf des neuen Relationsprüfers mit sechs frischen Antworten wurden neun von 48 Kandidaten bewertet. Unter diesen neun fand sich keine belegte Beziehung. Für den vollständigen neuen Portfolioauftrag liegt kein Snapshot vor. Die Fachpflichten im Modell bleiben offen. [Original, Fachbewertung und Empfängerdateien](med-004/README.md) · [Nativer Lauf und Grenzen des Vergleichs](med-004/laufnachweis.md)

## Was in den Ergebnisdateien früher sichtbar wird

Bei identischen gespeicherten Daten beginnt der Fachablauf im überarbeiteten HTML-Bericht des Falls SEAL-003 auf einem 320 Pixel breiten Bildschirm bei 1288 statt 4408 Pixeln. Im gedruckten HTML rückt er von Seite 4 auf Seite 2. Word nennt auf Seite 1, dass der Entwurf noch keine Modellelemente enthält, und zeigt die Übergabe- und Rückgabezweige aus dem Original. [Bildvergleich, Messbedingungen und Sichtprüfung](med-004/README.md)

<a id="archi"></a>

## Empfängerprüfung mit Archi 5.11.0

Archi 5.11.0 öffnete alle vier editierbaren Referenzmodelle und exportierte jede Datei erneut. Alle 16 Elemente und 13 gerichteten Beziehungen behielten ihre Kennungen, Typen, Endpunkte und bei Zugriffen ihren Lese- oder Schreibmodus. Die vier Sichten behielten ihre Platzierungen, Größe und Konnektoren. Bei den zweisprachigen Namen wurde in dieser Installation die englische Fassung ohne Sprachmarkierung zurückgegeben. Die mitgelieferten Originale enthalten weiterhin beide Sprachfassungen. Auch das aus dem nativen MED-004-Snapshot erzeugte Modell durchlief Archi mit demselben Fachknoten IP-1896 und null Beziehungen. [Vergleich aller fünf Modellpaare mit einzelnen Rückgabedateien](archi/reference-views.json)

Die Abbildung stammt aus dem HTML-Bericht, den Archi selbst nach dem Import erzeugte. Die Reservierung steht rechts als geschriebenes Geschäftsobjekt. Der Buchungsschritt liest die Ressourcenbeschreibung und den Kalender.

![Von Archi gerenderte Referenzsicht für eine bestätigte Ressourcenbuchung](archi/RESOURCE_BOOKING-in-Archi.png)

Die installierte Linux-Fassung von Archi 5.11.0 las die unveränderte Datei `modell.archimate.xml` aus dem [Formatbeispiel](../administrative-architecture/formatbeispiel.zip) und exportierte sie erneut. Die Datei verwendet das Workbench-Profil `taxonomy-archimate-3.1-v4`. Die Rückgabe erhielt vier Elemente mit ihren Typen, drei Beziehungen mit ihren gerichteten Endpunkten und die eine Sicht samt vier geometrisch identischen Platzierungen und drei Verbindungen. Der produktive Taxonomy-Reader für die begrenzte Rückübernahme akzeptierte die Rückgabe zusammen mit dem ursprünglichen Export. Das Beispiel dient der Prüfung des Austauschformats.

Die Darstellung änderte sich. Unter anderem entfielen vier Knotenbeschriftungen, und elf typisierte Eigenschaften erhielten den Typ String. Der Vergleich weist außerdem weggelassene Sprachmarkierungen, Ordner und ergänzte Standardstile aus. Wer eine Lieferung weiterbearbeitet, behält Original und Rückgabe gemeinsam. EA-/MDG-Abnahme und Nutzerstudien haben eigene Prüfgegenstände. [Maschinenlesbarer Befund und Prüfsummen](archi/archi-5.11.0.json) · [Originale Archi-Rückgabe, gzip](archi/returned.archimate.xml.gz)

## Nächster fachlicher Ausbau

1. **Übergaben mit beiden Seiten prüfen.** Aus der Quellpassage Absender, Empfänger, Gegenstand und Bedingung als Prüfauftrag gewinnen. Dem Relationsprüfer nur Gegenstellen aus der gespeicherten Kandidatenauswahl anbieten. Einen Haupt- oder Ausnahmeweg erst werten, wenn die Gegenstelle den Zustandsübergang bestätigt. Für MED-004 sind die Lehrkraft im Nachforderungszweig und das Lager im Freigabezweig verschiedene Empfänger.
2. **Die Identität über mehrere Schritte verfolgen.** Bei „derselben Inventarnummer“ müssen Antrag, Abholschein und Ausgabe auf dieselbe Kamera verweisen. Eine ausgetauschte Nummer oder ein vertauschter Empfänger muss die Abnahme scheitern lassen. Ein projektnaher Anzeigename kann den Katalogbegriff daneben erläutern. Kennung, Quellzitat und Herkunft bleiben erhalten.
3. **Zeit bis zum fachlich brauchbaren Stand messen.** Vor dem Versuch festlegen, welche Pflichtpfade und Gegenproben für die Übergabe erfüllt sein müssen. Vorschauzeit, Modellwartezeit, Zahl frischer Aufrufe sowie aktive Bearbeitungszeit in Taxonomy und im Zielwerkzeug getrennt protokollieren. Die Organisationsabnahme im [Testdrehbuch](../reference-architecture-playbook.md#organisationsabnahme) beschreibt denselben Aufgabenvergleich mit und ohne Taxonomy.
