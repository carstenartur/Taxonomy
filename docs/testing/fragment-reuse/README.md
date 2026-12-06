# Wiederverwendbare C3-Teilarchitekturen prüfen

Die optionale Vorschau prüft Anforderungstext gegen den [versionierten Musterkatalog](../../../taxonomy-knowledge/src/main/resources/catalogue/fragments/c3-fragments-v2.json). Ein Treffer benennt Textstellen und passende C3-Kandidaten. Die tiefe Analyse entscheidet anhand der Quellen, welche Elemente und gerichteten Beziehungen sie begründen kann. Eine fachliche Abnahme prüft anschließend, ob der Entwurf Haupt- und Ausnahmewege tatsächlich erklärt.

| Muster | Welche Aussage lässt sich prüfen? |
|---|---|
| Antrag, Prüfung und Entscheidung | Liegen ein Antrag, seine Prüfung und die Entscheidung im beschriebenen Verfahren vor? Ein ausdrücklich widerrufener Schritt verhindert die Aktivierung. |
| Nachweisabruf und Zuordnung | Wird ein Nachweis angefordert oder abgerufen und einem konkreten Vorgang zugeordnet? |
| Angebot an die Warteliste | Erhält die nächste berechtigte Person eine frei gewordene Ressource angeboten? Angaben zur Annahmefrist und zum Zustellweg bleiben an den Wortlaut gebunden. |
| Verbindliche Ressourcenbuchung | Enthält der örtliche Textzusammenhang eine Ressource, einen Kalender und eine verbindliche Buchung? Eine bloße Kalenderansicht oder unverbindliche Option reicht dafür nicht aus. |

Jede Edition legt pro Muster die erforderlichen und optionalen Rollen, den Suchbereich im Text sowie die C3-Kennungen und UUIDs fest. Sie ist für die im Katalog benannten Arbeitsmappen bestimmt. Der Server bereitet die Suchausdrücke einmal vor und verwendet bei einer Anfrage dieselben Rollenbefunde für die Kandidatenauswahl und ihre Darstellung. Ausgewählte Taxonomiebereiche, die gebundene Katalogfassung und die strikte ADMBw-Vorgabe gelten auch für die Vorschläge. Gespeicherte Pläne bewahren ihre Edition und ihren damaligen Befund.

### Ein weiteres Muster beitragen

1. Mit dem Fachbereich einen wiederkehrenden Ablauf auswählen. An zwei unterschiedlich formulierten Originalen festhalten, welche Aussagen für einen Treffer erforderlich sind, welche optional sind und welche Aussage eine Rücknahme auslöst. Einen fachfremden Text als Gegenprobe zurückhalten.
2. Eine neue Edition des JSON-Katalogs anlegen. Pro Muster eine Ankerrolle, das Satzfenster und die deutsch- und englischsprachigen Suchausdrücke angeben. Die passenden C3-Elemente in den zugelassenen Arbeitsmappen nachschlagen und ihre Codes und UUIDs an die jeweiligen Rollen binden.
3. Die neue Edition und ihre Kennungen in [ArchitectureFragmentMatch](../../../taxonomy-domain/src/main/java/com/taxonomy/dto/ArchitectureFragmentMatch.java) versionieren. Die deutschen und englischen Oberflächentexte für das Muster und seine Rollen ergänzen. Eine bereits gespeicherte Edition muss sich mit ihrer ursprünglichen Begründung wieder öffnen lassen.
4. Mit dem echten C3-Katalog den aktiven Treffer, eine Rücknahme und eine unvollständige Beschreibung prüfen. In der Vorschau die Fundstellen bis zum Wortlaut verfolgen. Erst der gespeicherte Entwurf und die unabhängige Fachprüfung zeigen, ob ein Muster auch die Übergaben und Ausnahmen besser abdeckt. [Tests mit Katalog und Vorschau](../../../taxonomy-analysis/src/test/java/com/taxonomy/analysis/relations/AdministrativeFragmentFactorialTest.java)

## Geschwindigkeit und Genauigkeit der Vorschau

Gemessen wurde die lokale lexikalische Vorschau mit der vollständigen zweisprachigen C3-Arbeitsmappe und sechs Kontrolltexten. Vier Java-25-Prozesse wechselten die Reihenfolge zwischen den Ausgangs- und Kandidatenständen. Nach 30 Aufwärmdurchgängen wurden je Prozess 50 Durchgänge pro Text gemessen. Für jeden Stand liegen 600 Beobachtungen vor. Der Median sank von 1,981 auf 1,243 ms, das 95. Perzentil von 3,885 auf 2,298 ms. In beiden Varianten war der Katalog bereits geladen. Modellserver, HTTP, Browser und Datenbank sind in diesen Zeiten nicht enthalten. [Messreihen und Bedingungen](preview-timings.json)

Im Kontrollkorpus wurden die bestätigten Buchungen auf Deutsch und Englisch erkannt. Das unverbindliche Angebot blieb unvollständig. Einen widerrufenen Schritt hatte die Ausgangsfassung noch vorgeschlagen. Der neue Stand schloss ihn aus. Beim Satz mit dem getrennten Verb „ruft … ab“ erkannte der neue Stand den Abruf eines Nachweises. Der fachfremde Kontrolltext ergab weiter keinen Vorschlag.

## Was in den Ergebnisdateien früher sichtbar wird

Bei identischen gespeicherten Daten beginnt der Fachablauf im überarbeiteten HTML-Bericht des Falls SEAL-003 auf einem 320 Pixel breiten Bildschirm bei 1288 statt 4408 Pixeln. Im gedruckten HTML rückt er von Seite 4 auf Seite 2. Word nennt auf Seite 1, dass der Entwurf noch keine Modellelemente enthält, und zeigt die Übergabe- und Rückgabezweige aus dem Original. [Bildvergleich, Messbedingungen und Sichtprüfung](med-004/README.md)

<a id="archi"></a>

## Empfängerprüfung mit Archi 5.11.0

Die installierte Linux-Fassung von Archi 5.11.0 las die unveränderte Datei `modell.archimate.xml` aus dem [Formatbeispiel](../administrative-architecture/formatbeispiel.zip) und exportierte sie erneut. Die Datei verwendet das Workbench-Profil `taxonomy-archimate-3.1-v4`. Die Rückgabe erhielt vier Elemente mit ihren Typen, drei Beziehungen mit ihren gerichteten Endpunkten und die eine Sicht samt vier geometrisch identischen Platzierungen und drei Verbindungen. Der produktive Taxonomy-Reader für die begrenzte Rückübernahme akzeptierte die Rückgabe zusammen mit dem ursprünglichen Export. Das Beispiel dient der Prüfung des Austauschformats.

Die Darstellung änderte sich. Unter anderem entfielen vier Knotenbeschriftungen, und elf typisierte Eigenschaften erhielten den Typ String. Der Vergleich weist außerdem weggelassene Sprachmarkierungen, Ordner und ergänzte Standardstile aus. Wer eine Lieferung weiterbearbeitet, behält Original und Rückgabe gemeinsam. EA-/MDG-Abnahme und Nutzerstudien haben eigene Prüfgegenstände. [Maschinenlesbarer Befund und Prüfsummen](archi/archi-5.11.0.json) · [Originale Archi-Rückgabe, gzip](archi/returned.archimate.xml.gz)
