# Taxonomy Architecture Analyzer — Benutzerhandbuch

Die Screenshots verwenden deterministische Mock- oder ausdrücklich gekennzeichnete Demodaten. Der [Bildnachweis](../images/documentation-screenshots.json) nennt den exakten Quellstand und die Bildprüfsummen; Beispielbewertungen belegen keine Qualität eines realen KI-Anbieters.

## Schnellster Weg — Ihre erste Analyse in 5 Schritten

| Schritt | Aktion | Wo |
|:---:|---|---|
| **1** | Melden Sie sich mit Ihrem zugewiesenen Konto an; das dokumentierte Bootstrap-Verfahren ist nur für die erstmalige lokale Administration vorgesehen | Anmeldeseite unter `http://localhost:8080` |
| **2** | Geben Sie den zu bewertenden Bedarf ein | Öffnen Sie **Anforderung** und schreiben Sie den Text in das Feld für die Geschäftsanforderung. |
| **3** | Erzeugen Sie die Analyse und die Architekturansicht | Aktivieren Sie **Architekturansicht** und wählen Sie **Mit KI analysieren**. |
| **4** | Prüfen Sie die Ergebnisse | Öffnen Sie unter **Anforderung** einen bewerteten Taxonomieknoten. Wählen Sie unter **Architektur** die **Aktuelle Analyse**, um die vorgeschlagenen Elemente und Beziehungen zu prüfen. |
| **5** | Exportieren Sie das angezeigte Ergebnis | Lassen Sie unter **Architektur** die **Aktuelle Analyse** ausgewählt. Öffnen Sie **Export** und wählen Sie beispielsweise SVG oder PDF. |

> **Sicherheit:** Es gibt kein wiederverwendbares Standardpasswort. Nutzen Sie Ihr zugewiesenes Konto. Für die erstmalige lokale Administration gelten das konfigurierte Passwort oder die eigentümergeschützte Bootstrap-Datei. Produktive lokale Anmeldung und Keycloak/OIDC haben unterschiedliche Einrichtungsvorgaben; siehe [Sicherheit](SECURITY.md) und [Keycloak-Einrichtung](KEYCLOAK_SETUP.md).

> **Beispielanforderung:** _„Bereitstellung einer integrierten Kommunikationsplattform für Krankenhauspersonal, die einen Echtzeit-Sprach- und Datenaustausch zwischen Abteilungen ermöglicht."_

Das System untersucht den ausgewählten Taxonomieumfang hierarchisch und erhält Teilergebnisse, Begründungen und Fortschritt. Bewertete, ausgeschlossene, offene und nicht ausgewählte Knoten sind zu unterscheiden; nicht jeder Katalogknoten erhält eine eigene Modellbewertung. Ein vollständiger Lauf kann typisierte Architekturbeziehungen zur Prüfung und zum Export vorschlagen.

![Bewerteter Zweig User Applications mit deterministischen Mock-Werten](../images/15-scored-taxonomy-tree.png)

**Bereit für mehr?** Lesen Sie weiter für die vollständige Anleitung, oder springen Sie zu [Architekturansicht](#7-architecture-view), um zu erfahren, wie die Architektur generiert wird.

> 💡 **Neue Benutzer:** Beginnen Sie mit dem Kernarbeitsablauf (Analysieren → Architektur → Export).
> Mit der [Anforderungsklärung](#requirement-clarification-workflow) führen Sie Fragen zu gespeicherten Entscheidungen; [Analyseumfang und Fortschritt](#analysis-scope-and-progress) erläutern die Steuerung des Arbeitsaufwands.

<a id="architecture-source-context"></a>
## Den Bezug zur Anforderung beim Ansichtswechsel behalten

Die gemeinsame Navigation verbindet Analyse, Projekte, Anforderungsdetail,
Architekturansicht, Editor und Versionierung. Der Kontext nennt Architektur,
Projekt und Anforderung mit lesbaren Namen und Fachschlüsseln. Aktuelle Textversion,
Quellversion und gewählter Modellstand haben verschiedene Bedeutungen.

Projektübersicht und Analyse zeigen diesen Kontext zunächst auf allen Bildschirmgrößen
eingeklappt. Gewählter Stand sowie Hinweise zu Schreibschutz, ausstehender Veröffentlichung,
Konflikten oder notwendiger Prüfung bleiben sichtbar. Die Zeile mit Architekturtitel und aktueller Auswahl öffnen, um
Kontext und **Anforderungen, Realisierung und Historie** einzusehen. Ohne
Architekturkontext steht dort **Ausgewählter Kontext**. Anforderungsdetail,
gespeicherte Architekturansicht, Editor und Versionierung zeigen den Kontext ausgeklappt.

Darin enthält **Technische Details** exakte Repository-/Workspace-Kennungen, vollständigen
Commit und vorhandene Snapshot-/Versions-IDs. Die bestehenden kontextsensitiven
Hilfelinks erläutern den gewählten Arbeitsablauf.

| Ansicht | Dargestellte Quelle oder Stand |
|---|---|
| Analyse | Aktiver Analyseentwurf oder ausdrücklich geladenes gespeichertes Ergebnis; das Öffnen legt keine Projektanforderung an. |
| Projekte | Aktuelles Portfolio des ausgewählten Projekts in seinem Workspace; die Architektur kann auch spätere Projekte tragen. |
| Anforderungsdetail | Stabile Anforderung und aktuelle Textversion, mit früheren Versionen und getrennt gewählten Snapshots. |
| Architekturansicht | Eingefrorener Analysesnapshot und seine ursprüngliche Anforderungsversion. |
| Architektureditor | Aktuelles Arbeitsmodell oder ausdrücklich gewählte semantische Revision/Git-Checkpoint; kann vom Quellsnapshot abweichen. |
| Versionierung | Branches, Checkpoints und Integrationszustand der ausgewählten Architektur. |

Der aktuelle Anforderungskopf kann Version 2 zeigen, während ein gewähltes
historisches Modell Version 1 enthält. Die historische Auswahl schreibt weder
aktuellen Text noch Snapshot-Quelle um. **Aktuellen Arbeitsstand anzeigen**,
**Aktualisieren** und Zurück/Vorwärts im Browser halten Editor, Lifecycle
und Kontext auf demselben geladenen Modell. Frühere Revisionen und Git-Checkpoints
sind schreibgeschützt und ohne heutige Portfolioüberblendung.

Die gespeicherte Architekturansicht nennt Projekt, Anforderung und Analyse.
**Anforderung und Nachweise** führt zu genau dieser Analyse zurück;
**Anforderung klären** öffnet den zugehörigen Klärungsbereich.
**Projektportfolio** wählt das entsprechende Projekt aus. Die Links behalten den
ausdrücklich gewählten Arbeitsbereich bei, auch den gemeinsamen Arbeitsbereich.
Die aktive Auswahl eines anderen Tabs ersetzt diesen Bezug nicht.

**Architektur-Arbeitsstand öffnen** öffnet den aktuellen Editorstand des
aufgezeichneten Repositorys und Zweigs. Dabei wird das Analyseergebnis weder in
den Editor importiert noch der unveränderliche Snapshot bearbeitet. Im Editor
bleibt **Zurück zur Ausgangsanalyse** erhalten, auch nach dem Anlegen eines
privaten Arbeitsbereichs. Fehlt das aufgezeichnete Repository oder der Zweig,
erklärt die Architekturansicht, warum dieser Editorübergang nicht verfügbar ist.

Angenommene Editoränderungen werden als Operationen mit eigener Undo-/Redo-Historie
gespeichert. **Checkpoint/Version erstellen** hält eine Git-Version fest.
Element- und Historienlisten sind separat scrollbar und per Tastatur erreichbar.

**Katalogzuständigkeiten** in der Analyseansicht enthält den **Excel-Import und -Export**.
Der Export schreibt jede direkte Zuordnung in eine Zeile. Untergeordnete Taxonomieelemente
erben ihre Zuständigkeit beim Wiedereinlesen weiterhin vom übergeordneten Element.

Wählen Sie zum Import eine `.xlsx`-Datei. Die Vorschau zeigt das erste Tabellenblatt.
Wählen Sie dort die Spalte mit der Taxonomie-ID und die Spalte mit dem Organisationselement
und geben Sie an, ob die erste Zeile eine Überschrift enthält. Eine Zelle wie
`bp-1000 Geschäftsprozess` bezeichnet `BP-1000`. Für Organisationen können Sie einen
eindeutigen Namen, eine vorhandene Organisations-ID oder einen Pfad wie
`Verwaltung / Personal` verwenden. Die Prüfung zeigt neue Organisationselemente und
meldet Fehler mit der Zeilennummer. Mit der Bestätigung werden alle Änderungen gemeinsam
übernommen. Leere Organisationszellen überspringt der Import.

Fehlen IDs im ausgewählten Katalog, können Sie **Unbekannte Taxonomie-IDs überspringen**
einschalten und die Vorschau erneut prüfen. Die Vorschau nennt die Anzahl und die
Excel-Zeilennummern aller ausgelassenen Zuordnungen. Nur die gültigen Zuordnungen
werden übernommen; für ausgelassene Zeilen werden keine Organisationselemente angelegt.
Der Import leitet aus unbekannten IDs weder einen Elternknoten noch eine Ersatzzuständigkeit
ab. Mehrdeutige IDs oder Organisationsnamen und widersprüchliche Zuordnungen müssen
weiterhin geklärt werden. Enthält die Datei danach keine Änderungen, bleibt die Übernahme
deaktiviert. Bei jeder neu ausgewählten Datei ist die Option zunächst ausgeschaltet.

**Übernahme dieses Snapshots prüfen** startet die ausdrückliche Übernahme einer
eingefrorenen Analyse. Erstellen Sie bei Bedarf eine private Arbeitskopie und wählen
Sie **Snapshot-Übernahme prüfen**. Die Vorschau zeigt Quelle, Zielrevision sowie
ergänzte und wiederverwendete Elemente und Beziehungen. Vorhandene Bearbeitungen,
Zuständigkeiten und Beziehungsentscheidungen bleiben erhalten; abweichende Quellwerte
werden zum Vergleich angezeigt. Typ- und Quellidentitätskonflikte verhindern die
Bestätigung. Neue Beziehungen bleiben vorgeschlagen.

**Diesen eingefrorenen Snapshot übernehmen** speichert eine einzelne rückgängig
machbare Editoroperation. Die kanonische Sicht behält die exakt gespeicherten
Beziehungen und die ursprüngliche Anforderungsversion. Spätere Textänderungen
ersetzen diese Herkunft nicht. **Gesamte bearbeitbare Architektur** zeigt das ganze
Modell. Die erneute Übernahme derselben Quelle öffnet die vorhandene Sicht. Der
Quelllink führt auch nach dem Anlegen einer Arbeitskopie zum ursprünglichen
Repository, Arbeitsbereich und Branch zurück.

<a id="analysis-requirement-promotion"></a>
## Eine Analyse als Projektanforderung speichern

Geben Sie auf der Analyseseite Text ein und wählen Sie **Mit KI analysieren**, um einen Entwurf zu analysieren. **In einem bestehenden Projekt prüfen** öffnet die Anforderungsprüfung. Dort können Sie eine Anforderung anlegen, eine vorhandene verknüpfen oder eine neue Textversion vorschlagen. **Projekt mit diesem Text anlegen** übernimmt den Text in ein neues Projekt. Wählen Sie in den Anforderungsdetails die gewünschte Textversion und klicken Sie auf **Ausgewählte Version analysieren**. Wenn der Auftrag endet, bleibt diese Version für einen weiteren Start ausgewählt. Der Auftrag und seine Wiederholungen verwenden diese Version auch dann, wenn die Anforderung in einem anderen Tab bearbeitet wird.

Beim Start speichert die Anwendung den ausgewählten Modellstand, den Analyseumfang und die Regeln des Architekturauftrags. Hat ein älterer Modellstand keinen Katalogverweis, bleibt seine Herkunft als ungeklärt ausgewiesen. Eine neue Analyse hält die für diesen Lauf verwendete Kataloggeneration gesondert fest. Ist eine ausdrücklich referenzierte Generation nicht mehr lesbar, zeigt der Start einen Konflikt.

Das Speichern einer Arbeitsanalyse in ein Projekt ist eine ausdrückliche Aktion.
Eingangstext prüfen und im
[Intake-Ablauf](PROJECT_REQUIREMENT_PORTFOLIO.md#requirement-intake) `NEW`, `CHANGE`
oder `LINK` wählen. Kandidatenvorschläge legen nicht stillschweigend Anforderungen
an und ersetzen keine vorhandene Version.

Beim Speichern einer neuen Version muss der geladene Analysekontext die ursprüngliche
Anforderungsversion identifizieren. Eine fehlende oder inzwischen veraltete Quellversion
führt zu einem ausdrücklichen Hinweis. Anforderungsdetails öffnen, aktuelle Version
vergleichen und erneut entscheiden. Die Aktion wählt nicht stillschweigend den
neuesten Text als Ziel.

Während des Speicherns neu eingegebener Text bleibt vom abgesendeten Stand getrennt.
Die abgesendete Version kann erfolgreich gespeichert sein, während das Formular
mit neueren Eingaben offen bleibt. **Gespeicherte Anforderung öffnen** zeigt das
gespeicherte Ergebnis in einem neuen Tab und verwirft den späteren Entwurf nicht.
Auch `LINK` erhält den eingegebenen Text, weil Verknüpfen den gespeicherten
Anforderungswortlaut nicht ersetzt. Ein ausstehender Git-Checkpoint behält den
exakten Vorgang für die Wiederholung. Veröffentlichungszustand prüfen, bevor der
gespeicherte Beitrag als abgeschlossene Git-Version behandelt wird.

<a id="requirement-clarification-workflow"></a>
## Eine Anforderung durch Architektur und Entscheidungen klären

Die Architektur bleibt nach einem Projektabschluss erhalten. Ein Folgeprojekt kann
eine neue Anforderung, eine neue Version der ursprünglichen Anforderung oder einen
Verweis darauf beitragen. In der
[Eingangsprüfung](PROJECT_REQUIREMENT_PORTFOLIO.md#requirement-intake) ausdrücklich
`NEW`, `CHANGE` oder `LINK` wählen. Ursprüngliche Identität und späterer Projektbeitrag
bleiben nachvollziehbar.

In **Anforderungen, Realisierung und Historie** die **Textversion im gewählten Stand** mit der
geprüften Version vergleichen. Teilweise/vollständige Umsetzung ist eine menschliche
Prüfung gegen exakte Architekturabhängigkeiten. Geänderter Text oder Nachweis
benötigt erneute Prüfung; ein Analysewert ist kein Umsetzungsfortschritt. Siehe
[Lifecycle-Anleitung](PROJECT_REQUIREMENT_PORTFOLIO.md#architecture-lifecycle),
[Git-Historie](PROJECT_REQUIREMENT_PORTFOLIO.md#requirement-history) und
[Konfliktabgleich](ARCHITECTURE_EDITOR.md#editor-version-reconciliation).

Verwenden Sie **Projekte** und die Detailseite der Anforderung für einen
gespeicherten, nachvollziehbaren Ablauf. Der Diagrammexport muss nicht das Ende
der Anforderungsanalyse sein.

| Schritt | Ihre Handlung | Was getrennt bleibt |
|---|---|---|
| Quelle festlegen | Anforderung speichern/importieren und deren Version mit einem Analysesnapshot auswählen. | Originaltext und frühere Versionen bleiben erhalten. |
| Vorschlag prüfen | Neuformulierungsangebot anfordern; Text, Architekturbezüge und Fragen prüfen. | Ein gespeicherter Anfangsentwurf oder abgeschlossener Lauf ist keine Freigabe. |
| Entscheidungen klären | Fragen beantworten, zurückstellen oder als nicht zutreffend markieren; Konflikte und Textvorschläge prüfen. | Das Modell entscheidet nicht an Ihrer Stelle; manuelle Entwürfe bleiben geschützt. |
| Übernahme prüfen | Den genauen gespeicherten Endtext und Warnungen prüfen, eine Begründung angeben und ausdrücklich bestätigen. | Die Übernahme erzeugt/aktiviert einen Anforderungsentwurf, keine freigegebene Architektur. |
| Erneut analysieren | Eine neue Analyse der übernommenen Version gesondert starten. | Frühere Nachweise und die Herkunft übernommener Entscheidungen bleiben erhalten. |
| Begründung sichern | Eine gespeicherte Revision oder den Übernahmenachweis exportieren und bei Bedarf einen ausdrücklichen Checkpoint anlegen. | Ungespeicherter Browsertext gehört nicht zum historischen Export. |

Ein gespeichertes Analyseergebnis kann bereits konkrete Rückfragen enthalten. Öffnen Sie in der Anforderungsdetailseite unter **Analysen** den gewünschten Snapshot und wählen Sie **Analysefragen beantworten…**. Die Fragen beziehen sich auf genau diese Textversion. Geben Sie Ihre Entscheidung ein und wählen Sie **Betroffene Abschnitte neu formulieren**. Prüfen Sie die Änderungen in der Vorschau, bevor Sie die neue Anforderungsversion übernehmen und analysieren. Beim Ausbildungsportal kann so die Leseberechtigung für Protokolle geklärt werden, während die gesonderte Ausbildersicht auf Bearbeitungsstände erhalten bleibt.

**Illustratives Beispiel, kein protokolliertes Modellergebnis:** „Mitarbeitende
sollen Arbeitszeiten mobil erfassen können“ kann Entscheidungen zur Offline-Erfassung
oder zu Korrekturberechtigungen erfordern. Der Nutzen ist nicht nur ein besserer
Satz: Sie prüfen den Architekturbezug einer Frage, halten Ihre Antwort fest und
übernehmen diese Entscheidung in die nächste ausdrücklich bestätigte Fassung.

Historische Vorschlagsberichte verwenden die für den jeweiligen Stand eingefrorenen
Quellen und Architekturnachweise, nicht den heutigen Katalog. Nachvollziehbarkeit
ist keine Bestätigung semantischer Vollständigkeit und garantiert keine identische
Antwort bei einer späteren Modellabfrage. Die gespeicherten Arbeitsabläufe erläutern
[Projektportfolio](PROJECT_REQUIREMENT_PORTFOLIO.md) und
[Architektureditor](ARCHITECTURE_EDITOR.md).

### Nach dem Schließen des Browsers weiterarbeiten

Sobald der Server die Analyse angenommen hat, können Sie den Browser schließen.
Melden Sie sich mit demselben Konto an und öffnen Sie denselben Arbeitsbereich,
dasselbe Repository und denselben Branch. Die Analyse zeigt den Fortschritt oder
das gespeicherte Ergebnis. Bei einer gezielten Prüfung öffnet sich die zuletzt
gespeicherte Live-Ansicht wieder. Öffnen Sie die Begründungen direkt am Element
oder an der Beziehung. Die Kennzeichnung als direkter oder indirekter Treffer
bleibt von der späteren Bewertung getrennt.

Die Anmeldung startet keine zweite Analyse. Pausierte Prüfungen warten auf Ihre
Entscheidung unter **Details / Fortsetzen**. **Lauf abbrechen** beendet die Arbeit
ausdrücklich. Die Zusage für angenommene Aufträge gilt weder für ungesendete
Eingaben noch für interaktive Rückfragen, die eine Antwort erfordern. Unter
**Projekte** sehen Sie eigene laufende und zuletzt beendete Analyseaufträge auch
nach einem Browserwechsel.

### Gespeicherte Projekt-Copilot-Arbeit fortsetzen

Das Öffnen einer Anforderung, Aktualisieren des Status und Wiederherstellen der Seite liest nur den gespeicherten Vorgang. Für unterbrochene Verarbeitung wählen Sie im Projekt-Copilot **Verarbeitung fortsetzen**. Dabei gelten die gespeicherten Einstellungen dieses Vorgangs auch nach einer Änderung der Vorgaben; ausstehende Ergebnisverarbeitung kann abgeschlossen werden. Erforderlich sind sowohl die Berechtigung zum Bearbeiten von Fachdaten als auch zur Analyseausführung. Abgebrochene Vorgänge lassen sich nicht fortsetzen. Bei ungewisser Antwort aktualisieren Sie vor einer erneuten Entscheidung den gespeicherten Status; der Browser wiederholt den POST nicht automatisch.

Bei einem Speicherstopp mit ungewissem Anbieteraufruf öffnen Sie **Gespeicherten Analysestand prüfen**. Im [Leitfaden zum Job-Center](PROJECT_REQUIREMENT_PORTFOLIO.md#portfolio-journal-recovery) stehen die Schritte zum Wiederholen oder Überspringen einzelner Fragen.

<a id="analysis-scope-and-progress"></a>
## Umfang auswählen und Fortschritt verstehen

Für automatische Analyse und Copilot wählen Sie die Teiltaxonomien und entweder
den vollständigen Modus oder **Nur Knotenbewertung**. Die Auswahl bleibt an den Lauf
gebunden und wird bei kompatibler Wiederholung/Fortsetzung sowie im JSON-Austausch
erhalten. Einstellungen für den nächsten Lauf verändern kein früheres Ergebnis.

**Weitere Teiltaxonomien ergänzen:** Lassen Sie die Anforderung unverändert, wählen
Sie weitere Bereiche oder **Alle Teiltaxonomien** und klicken Sie erneut auf
**Copilot** oder **Mit KI analysieren**. Beide Aktionen behalten die gespeicherten
Bewertungen und Begründungen bei und bearbeiten nur neue oder noch offene Arbeit
innerhalb der aktuellen Auswahl. Bereits abgeschlossene Bewertungen, einschließlich
gültig ausgeschlossener Zweige, werden nicht erneut beim Anbieter angefragt. Ist die
Auswahl bereits vollständig bewertet und sind Modus und Option für die
Architekturansicht unverändert, wird der vorhandene Stand angezeigt.

Die Auswahl bestimmt die nächste Arbeit; **Umfang des Ergebnisses** zeigt den
gesamten erhaltenen Ergebnisstand. Beispiel: Nach einer teilweise abgeschlossenen
BP-Analyse ergänzt die Auswahl CP nur CP und erhält die offenen BP-Bereiche.
**Alle Teiltaxonomien** bezieht auch die noch offenen BP-Bewertungen ein. Solange ein
Lauf läuft, pausiert ist oder sein Ausgang unbekannt ist, öffnet ein erneuter Start
seinen Analyse-Status. Die neue Auswahl bleibt erhalten; es startet kein zweiter Lauf.

Eine geänderte Anforderung, Anbieterauswahl, Analysesprache oder Modellgrundlage
führt zu einer neuen Analyse. Lokal bearbeitete Bewertungen und Begründungen werden
nicht still überschrieben: Im Analyse-Status können Sie den gespeicherten Stand laden
oder ausdrücklich eine neue Analyse starten. Wird eine Ergänzung wegen einer
geänderten gespeicherten Grundlage abgewiesen, etwa nach einem Wechsel des
Server-Standardanbieters, bleiben die bisherigen Ergebnisse erhalten; der
Analyse-Status bietet ebenfalls **Neue Analyse mit aktueller Auswahl
starten** an. Diese Aktion steht auch nach einem bestätigten Abbruch zur Verfügung;
das Teilergebnis bleibt bis zu Ihrer Entscheidung sichtbar. Diese ausdrückliche
Wahl ersetzt die sichtbaren Ergebnisse.

Ausgewählte Wurzeln begrenzen Bewertung und Relationsquellen. Im vollständigen
Modus können weiterhin passende Relationsziele aus anderen Teiltaxonomien untersucht
werden. „Nur Taxonomien“ führt keine Relationssuche oder relationenabhängige
Architekturableitung aus und ist keine abgeschlossene vollständige Architekturanalyse.

Nach einem gespeicherten Lauf mit **Nur Knotenbewertung** ergänzt **Relationssuche ergänzen** die Beziehungen. Die vorhandenen Bewertungen und Begründungen bleiben erhalten. Der zusätzliche Schritt verwendet die ursprüngliche Anforderung, Taxonomie und Anbieterauswahl. Nach einem Neuladen steht er im selben Workspace wieder zur Verfügung. Geänderte Eingaben, bearbeitete oder ergänzte Bewertungen und Begründungen sowie ältere Importe ohne passenden gespeicherten Lauf werden mit einer Erklärung abgewiesen; starten Sie dann eine neue Knotenbewertung. Eine pausierte oder mit offenen Prüfungen beendete Relationssuche lässt sich über diese Prüfungen fortsetzen.

Bei einer angenommenen Ergänzung werden Architekturansicht und Relationsbericht
aus dem neuen Ergebnis übernommen. Eine frühere Ansicht für einen kleineren Umfang
gilt nicht für die erweiterten Ergebnisse. **Nur Knotenbewertung** enthält keine
Relationsansicht; bis zur Annahme oder bei einer abgewiesenen Ergänzung bleibt der
bisherige Stand sichtbar.

Im Analyse-Status bleibt jede ausgewählte Teiltaxonomie in derselben Reihenfolge und behält ihren Knotenbalken auch während der Relationssuche. Die zunächst aufgeklappte Liste kann eingeklappt werden. Solange der Umfang noch nicht feststeht, zeigt die Anzeige keinen festen Prozentwert.

| Anzeige | Bedeutung |
|---|---|
| Kennzahlen je Teiltaxonomie | Gesamtzahl, verarbeitete Knoten, Knoten mit Bewertung größer null und bereits auf Blätter verteilte Prozente. „Verarbeitet“ umfasst direkte Bewertungen und durch eine gültige übergeordnete Entscheidung ausgeschlossene Nachfahren. Blattprozente zählen übergeordnete Budgets und eigenständige Produkteignungen nicht nochmals mit. |
| Knotenbalken | Offene, ausgeschlossene, mit null bewertete und positiv bewertete Knoten sind farblich getrennt. Fehlen bei älteren Ergebnissen Trefferzähler, bleibt dieser Anteil neutral und wird als unbekannt bezeichnet. |
| Relationssuche | Im selben Balken werden vollständig geprüfte positive Quellknoten grün und ungeklärte Quellen orange. Der aktuelle Suchbereich erhält eine Randmarkierung. Eine abgeschlossene Quellenprüfung muss keine Beziehung ergeben. Der separate Gesamtbalken zählt Suchaufträge; eine Quelle kann mehrere Aufträge auslösen. |
| Gefundene Beziehungen | Ergebniszahl der Relationssuche; sie misst keinen Arbeitsfortschritt und bedeutet keine menschliche Freigabe. |

Abbruch oder Fehler füllen offene Balken nicht nachträglich auf. Technische Statuscodes, Speicherwerte und Verbindungsdetails stehen unter **Technische Details**. **Ausblenden** schließt die Anzeige; der Lauf arbeitet weiter. Über den Knopf **Analyse-Status** im Anforderungsarbeitsbereich öffnen Sie sie wieder.

Direkt bewertete Knoten, durch eine gültige Nullbewertung ausgeschlossene Nachfahren,
offene und nicht ausgewählte Knoten sind unterschiedlich zu lesen. Budgetende,
Fehler oder ein nicht besuchter Zweig sind keine negative fachliche Bewertung.
Bei kompatibler Fortsetzung werden validierte Antworten wiederverwendet. „Alle
geplanten Aufgaben erledigt“ bezieht sich auf den konfigurierten Plan und beweist
nicht, dass jede denkbare Beziehung gefunden wurde.

Bewertungen sind je nach Verfahren Relevanzgewichte, Eignungswerte oder
Embedding-Ähnlichkeiten, keine kalibrierten Wahrscheinlichkeiten oder Belege einer
zwingenden Notwendigkeit. Lokales ONNX liefert Embeddings für Suche/Bewertung,
keine generative Relationsbewertung oder Neuformulierung. Die Sprachqualität hängt
vom Anbieter und Modell ab; deutsche und englische Oberflächen belegen keine gleiche
Modellqualität. Siehe [Gruppierung und Bewertung](TAXONOMY_SCORING.md).

---

## Inhaltsverzeichnis

[Anforderungsklärung](#requirement-clarification-workflow) · [Analyseumfang und Fortschritt](#analysis-scope-and-progress)

1. [Übersicht](#1-overview)
2. [Erste Schritte](#2-getting-started)
3. [Die Benutzeroberfläche verstehen](#3-understanding-the-interface)
4. [Eine Geschäftsanforderung analysieren](#4-analyzing-a-business-requirement)
5. [Die Taxonomie erkunden](#5-exploring-the-taxonomy)
6. [Arbeiten mit Analyseergebnissen](#6-working-with-analysis-results)
7. [Architekturansicht](#7-architecture-view)
8. [Den Graph Explorer verwenden](#8-using-the-graph-explorer)
9. [Arbeiten mit Beziehungsvorschlägen](#9-working-with-relation-proposals)
10. [Ergebnisse exportieren](#10-exporting-results)
    - [Berichte erstellen (MD/HTML/DOCX)](#10a-generating-reports-mdhtmldocx)
    - [Entscheidungsbericht konfigurieren (Word/HTML/JSON/Visio)](#configurable-decision-report)
11. [Suche](#11-search)
    - [Qualitäts-Dashboard](#11a-quality-dashboard)
    - [Beziehungs-Browser](#11b-relations-browser)
    - [Anforderungsabdeckung](#11c-requirement-coverage)
    - [Architektur-Lückenanalyse](#11d-architecture-gap-analysis)
    - [Architekturempfehlung](#11e-architecture-recommendation)
    - [Architekturmuster-Erkennung](#11f-architecture-pattern-detection)
    - [Architektur-DSL](#11g-architecture-dsl)
12. [Versionen-Tab](#12-versions-tab)
13. [Git-Status und Kontextleiste](#13-git-status-and-context-bar)
14. [Administration](#14-administration)
15. [Beziehungstypen-Referenz](#15-relation-types-reference)
16. [Tipps und Best Practices](#16-tips-and-best-practices)
17. [Glossar](#17-glossary)
18. [Fehlerbehebung](#18-troubleshooting)

---

<a id="1-overview"></a>
<a id="guide-section-1"></a>
## 1. Übersicht

Der **Taxonomy Architecture Analyzer** unterstützt Architektur- und Anforderungsarbeit in Behörden und Unternehmen: Aus natürlichsprachlichen Anforderungen entstehen überprüfbare Architekturvorschläge anhand des C3-Taxonomie-Katalogs. Kataloganalyse, Entscheidungsfragen, ausdrückliche Übernahme, gesonderte Reanalyse und historische Nachweise bilden einen zusammenhängenden Ablauf. Unterstützte Eingabesprachen und Ergebnisqualität hängen vom konfigurierten Anbieter/Modell ab, nicht allein von der Oberflächensprache.

**Für wen ist dieses Handbuch?**

- **Requirements Engineers**, die Anforderungen klassifizieren und Architektur-Elementen zuordnen müssen.
- **Architekten und Capability-Planer**, die katalogbasierte Architekturprototypen und schichtenübergreifende Abhängigkeiten erstellen und prüfen.
- **Analysten**, die die Taxonomiestruktur erkunden und KI-generierte Beziehungsvorschläge überprüfen.

**Was Sie mit der Anwendung tun können:**

| Aufgabe | Wo zu finden |
|---|---|
| Eine Anforderung analysieren und passende Taxonomieknoten anzeigen | Rechtes Panel → Business Requirement Analysis Karte |
| Die Taxonomie in verschiedenen visuellen Layouts durchsuchen | Linkes Panel → Ansichtsumschalter-Schaltflächen |
| Herausfinden, warum ein Knoten hoch bewertet wurde | Klicken Sie auf 📋 bei einem beliebigen bewerteten Knoten |
| Nach Taxonomieknoten suchen (Volltext, semantisch, hybrid, Graph) | Rechtes Panel → 🔍 Search Taxonomy Panel |
| Semantisch ähnliche Knoten finden | Klicken Sie auf 🔍 Similar bei einem beliebigen Taxonomieknoten |
| Vor- und nachgelagerte Abhängigkeiten verfolgen | Register **Graph** → Graph Explorer |
| Anforderungs-Auswirkungsanalyse durchführen | Graph Explorer → 🎯 Req. Impact Schaltfläche |
| Architekturlücken identifizieren | API: `POST /api/gap/analyze` (§11d) |
| Architekturempfehlungen erhalten | API: `POST /api/recommend` (§11e) |
| Architekturmuster erkennen | API: `GET /api/patterns/detect` (§11f) |
| Erweiterte Ausfallauswirkung mit Anforderungskorrelation | **Graph → Erweiterte Auswirkung** (§8) |
| KI-generierte Beziehungsvorschläge überprüfen, akzeptieren oder ablehnen | Rechtes Panel → Relation Proposals Panel |
| Qualitätsmetriken für Beziehungsvorschläge anzeigen | Rechtes Panel → 📊 Quality Dashboard Panel |
| Anforderungsabdeckung erfassen und analysieren | Rechtes Panel → 📋 Requirement Coverage Panel |
| Taxonomie-Beziehungen durchsuchen, erstellen oder löschen | Rechtes Panel → 🔗 Relations Browser Panel |
| Ein Diagramm oder Bewertungsbogen exportieren | **Architektur → Export** (Formate abhängig von Ergebnissen und Fähigkeiten) |
| Analyse als JSON speichern | **Architektur → Export → JSON** |
| Eine gespeicherte Analyse laden | **Architektur → Export → Load Scores** |
| Benutzerkonten oder Servereinstellungen verwalten | **Werkzeuge → Administration / Servereinstellungen** öffnen; Admin-Einträge richten sich nach den Serverfunktionen |

> Für die REST-API-Referenz, die von Entwicklern und Integratoren verwendet wird, siehe [API-Referenz](API_REFERENCE.md).

Im [Entscheidungsbericht](DECISION_RATIONALE_REPORT.md#source-process-review) können Sie Übergaben anhand der Originalstellen lesen und mit den Modellbelegen für dieselbe Pflicht vergleichen.

---

<a id="2-getting-started"></a>
<a id="guide-section-2"></a>
## 2. Erste Schritte

### Die Anwendung öffnen

Öffnen Sie Ihren Webbrowser und navigieren Sie zur Anwendungs-URL (zum Beispiel `http://localhost:8080` bei lokaler Ausführung oder die von Ihrem Administrator bereitgestellte Deploy-URL).

Melden Sie sich über die konfigurierte lokale Anmeldung oder Keycloak/OIDC an. Reguläre Benutzer verwenden ihre zugewiesenen Konten. Das lokale Bootstrap-Passwort dient der erstmaligen Administration und ist kein gemeinsames Benutzerkonto. Verfügbare Aktionen hängen von Rolle und Arbeitsbereichsberechtigung ab; das Öffnen eines Administrationsbereichs erteilt keine zusätzlichen Serverrechte.

> **Sicherheit:** Verwenden Sie die dokumentierte HTTPS- und Berechtigungskonfiguration. Lokale Erstadministration und Keycloak-Einrichtung sind getrennte Verfahren; siehe [Sicherheit](SECURITY.md) und [Keycloak-Einrichtung](KEYCLOAK_SETUP.md).

**Erstbenutzer** sehen ein **Willkommens-Overlay** mit einer 3-Schritte-Anleitung, die erklärt, wie Sie beginnen:
1. Beschreiben Sie Ihre Anforderung im Textbereich
2. Klicken Sie auf **Analyze with AI**
3. Erkunden Sie die Ergebnisse

Klicken Sie auf **Got it — let's start!**, um das Overlay zu schließen. Das Overlay wird bei nachfolgenden Besuchen nicht mehr angezeigt (wird im localStorage Ihres Browsers gespeichert). Um das Onboarding zurückzusetzen, öffnen Sie die Browser-Konsole und führen Sie `TaxonomyOnboarding.reset()` aus.


### KI-Verfügbarkeit prüfen

Klappen Sie den **Systemstatus** unter der Arbeitsbereichsnavigation auf, um die Anbieterbereitschaft zu prüfen:

- 🟢 **Grünes Badge** — die Anbieterbereitschaft wird angezeigt. Prüfen Sie den Funktionsumfang: Lokale Embeddings ermöglichen keine generative Relationsbewertung oder Textsynthese.
- 🔴 **Rotes Badge** — kein LLM-Anbieter ist konfiguriert; die Analyse ist nicht verfügbar. Kontaktieren Sie Ihren Administrator.

Öffnen Sie auf der Analyseseite **Hilfe → Über diese Anwendung** und gehen Sie zu **KI und Modelle**. Der lokale Encoder zeigt seinen Status und unter **Konfiguriertes Embedding-Profil** das erwartete Modell. Nach dem Laden zeigt **Geladenes Embedding-Artefakt** die Prüfsummen von Modell und Tokenizer sowie die Inferenzidentität. **Verifiziertes Upstream-Paket** bedeutet, dass die geladenen Dateien mit dem festgelegten Paket übereinstimmen. Die Anzeige nennt dessen Herkunft, Lizenz und Revision. Andere geladene Pakete tragen den Hinweis **Benutzerdefinierte oder unbekannte Herkunft**.

Unter **Serverseitig konfigurierter Analyseanbieter** stehen der Standardanbieter der Installation und sein Ausführungsmodus. Für einen einzelnen Lauf gilt die dafür getroffene Anbieterauswahl.

---

<a id="3-understanding-the-interface"></a>
<a id="guide-section-3"></a>
## 3. Die Benutzeroberfläche verstehen

Die Anwendung ist in zwei nebeneinander liegende Hauptpanels unterteilt.

![Englischer Analysearbeitsbereich vor dem ersten Lauf mit Befehlen, Arbeitsbereichen und eingeklappten Status-/Kontextdetails](../images/01-full-page-layout.png)

### Linkes Panel — Taxonomiebaum

Das linke Panel (breitere Spalte) zeigt den **Taxonomiebaum** an. Dies ist der vollständige Katalog der C3-Fähigkeiten, Dienste, Rollen und Informationsprodukte.

Am oberen Rand des linken Panels finden Sie:

- **Ansichtsumschalter-Schaltflächen:** 📋 List | 📑 Tabs | 🔆 Sunburst | 🌳 Tree | 🏆 Decision | 📋 Summary — wechseln Sie zwischen verschiedenen Visualisierungen der Taxonomie.
- **Expand All / Collapse All** — alle Knoten in der aktuellen Ansicht auf- oder zuklappen.
- **Taxonomie-Stamm-Auswahl** (nur Baumansicht) — wählen Sie, welcher Taxonomie-Stamm angezeigt werden soll.
- **Descriptions-Umschalter** — Beschreibungstext für jeden Knoten ein- oder ausblenden.

Die Legende unmittelbar über den Ergebnissen erklärt die Farben der gewählten Ansicht.

![Trefferfarben in der Listenansicht](../images/10-match-legend.png)

Jede Taxonomieknoten-Zeile zeigt:
- Den **Knotennamen** und seinen hierarchischen Code.
- Einen **Bewertungsbalken** und Prozentsatz (sichtbar nach der Analyse).
- **Knotenaktionen (⋯)** — verfügbare Aktionen eines Knotens öffnen, darunter Begründung und Graph-Werkzeuge.

![Linkes Panel — Taxonomiebaum in Listenansicht](../images/02-left-panel-list-view.png)

Exporte und das Laden gespeicherter Analysen befinden sich unter **Architektur → Export**. **Load Scores** ist innerhalb dieses Bereichs auch ohne vorhandene Bewertungen verfügbar.

### Rechtes Panel — Analyse und Werkzeuge

Das rechte Panel (schmalere Spalte) enthält alle interaktiven Werkzeuge:

- **Business Requirement Analysis Karte** — der Haupttextbereich, in dem Sie eine Anforderung eingeben und die Analyse ausführen.
- **Analyse-Status** — Fortschritt und Warnungen direkt im Analysebereich; Ausblenden bricht den Lauf nicht ab. Mit dem Knopf **Analyse-Status** im Anforderungsarbeitsbereich lässt er sich wieder öffnen.
- **Systemstatus** — Betriebs- und Anbieterstatusdetails aufklappen; Warnungen öffnen die Anzeige nicht selbsttätig.
- **Analyseprotokoll** (einklappbar) — Schritt-für-Schritt-Protokoll des Bewertungsprozesses.
- **Architekturansicht-Panel** — erscheint nach der Analyse, wenn das Architecture View-Kontrollkästchen aktiviert ist.
- **Register Graph** — öffnet den Graph Explorer; geben Sie einen Knotencode ein und führen Sie Upstream-, Downstream- oder Ausfallauswirkungs-Abfragen durch.
- **Relation Proposals Panel** — überprüfen, akzeptieren oder ablehnen Sie KI-generierte Beziehungsvorschläge.
- **LLM-Kommunikationsprotokoll** (nur Admin, einklappbar) — Roh-Prompt- und Antwortprotokoll.
- **LLM-Diagnose-Panel** (nur Admin, einklappbar) — Verbindungstest und Statistiken.
- **Prompt-Vorlagen-Editor** (nur Admin, einklappbar) — LLM-Prompt-Vorlagen anzeigen und bearbeiten.


### Navigationsleiste

Die Kopfzeile vereint Befehle und Arbeitsbereiche in einer kompakten Werkzeugleiste. Sie enthält fünf Befehlsmenüs:

| Menü | Befehle |
|---|---|
| **Datei** | Anforderung öffnen, Analyse beginnen/abbrechen, Entwurf speichern, Architekturversion anlegen, drucken und exportieren |
| **Bearbeiten** | Rückgängig/wiederholen sowie Architekturelemente anlegen/löschen |
| **Ansicht** | Versionshistorie, Modellquelltext (DSL), Zoom und Darstellungen des Taxonomiekatalogs |
| **Werkzeuge** | Graph Explorer, Integrationen, Darstellung, Oberflächensprache sowie freigegebene Administration und Servereinstellungen |
| **Hilfe** | Hilfe zur aktuellen Sicht, Handbuch und auf der Analyse-/Workspace-Seite Über |

Auf derselben Werkzeugleiste wählen **Projekte**, **Anforderung** und **Architektur** den Arbeitsbereich. Projekte öffnet die vorhandene Projektübersicht; Anforderung öffnet den aktuellen Analysearbeitsbereich. Historie und Quelltext sind Ansichten der Architektur. Kontextbezogene Aktionen stehen bei ihrer Anforderung oder ihrem Diagramm. Nicht verfügbare Befehle sind deaktiviert. Menü und Werkzeugknopf führen dieselbe Fachoperation aus.

Unter 1024 CSS-Pixeln enthält **Menü** dieselben fünf Befehlsgruppen; auf den schmalsten Bildschirmen zeigt der Knopf **☰**. Die drei Arbeitsbereiche bleiben auf derselben Werkzeugleiste erreichbar. Escape schließt die aktive Gruppe und setzt den Fokus auf deren Auslöser zurück; ein zweites Escape schließt das kompakte Menü. Links/rechts wechselt zwischen Befehlsgruppen, oben/unten zwischen verfügbaren Befehlen. Die Arbeitsbereichslinks sind mit Tab und Eingabe bedienbar.

**Systemstatus** und dessen Warn- und Bereitschaftshinweise stehen außerhalb der Befehlsmenüs. Analysefortschritt und der Knopf **Analyse-Status** gehören zum Anforderungsarbeitsbereich.

![Englisches Tools-Menü mit Darstellung, Sprache und berechtigten Administrationseinträgen](../images/14-navbar-settings.png)

### Dunkelmodus

Wählen Sie **Werkzeuge → Dunkles Design verwenden** oder **Helles Design verwenden**. Der Browser merkt sich die Auswahl über Arbeitsbereiche und eigenständige Seiten hinweg. Unter **Werkzeuge → Englisch / Deutsch** wechseln Sie die Oberflächensprache.

---

<a id="4-analyzing-a-business-requirement"></a>
<a id="guide-section-4"></a>
## 4. Eine Geschäftsanforderung analysieren

### Eine gute Anforderung formulieren

In der **Business Requirement Analysis** Karte im rechten Panel sehen Sie einen großen Textbereich mit der Beschriftung *„Geben Sie Ihre Geschäftsanforderung ein…"*.

Geben Sie Ihre Anforderung als klaren, imperativen Satz ein. Zum Beispiel:

> *„Bereitstellung einer integrierten Kommunikationsplattform für Krankenhauspersonal, die einen Echtzeit-Sprach- und Datenaustausch zwischen Abteilungen ermöglicht."*

Tipps für gute Anforderungen:
- Verwenden Sie die Begriffe Ihres tatsächlichen Fachgebiets und erläutern Sie Mehrdeutigkeiten. Formulieren Sie nicht nur für passende Katalogbezeichnungen um.
- Seien Sie spezifisch hinsichtlich der benötigten Funktion oder des gewünschten Ergebnisses.
- Formulieren Sie gezielt, aber erhalten Sie Bedingungen, Ausnahmen und Abhängigkeiten. Beachten Sie die angezeigten Eingabegrenzen; eine feste Wortzahl garantiert keine Genauigkeit.

![Business Requirement Analysis Karte](../images/04-analysis-panel-empty.png)

### Sprache der KI-Begründungen und Dokumente

Mit **KI-Antwortsprache** wählen Sie **Wie Oberfläche**, **Deutsch** oder **Englisch**. Die Voreinstellung folgt der Oberfläche. Die Auswahl gilt für neue Analysen und wird beim Start festgehalten; laufende, pausierte oder fortgesetzte Analysen behalten ihre Sprache. Sie können daher beispielsweise eine englische Oberfläche mit deutschen Begründungen verwenden.

**Dokumentsprache** ist unabhängig davon: **Wie Analyse** (Voreinstellung), **Wie Oberfläche**, **Deutsch** oder **Englisch**. Die Auswahl steht auch im Entscheidungsbericht-Dialog sowie als **Sprache für Word-Berichte** im Exportbereich der Architecture Workbench. Beide persönlichen Einstellungen werden für Ihren Account in diesem Browser gespeichert.

Die Dokumentsprache steuert generierte Überschriften und Beschriftungen in Word-, HTML- und Markdown-Berichten. Gespeicherte Begründungen behalten ihren Originaltext; SVG-, PDF- und Visio-Diagramme behalten ihre bisherigen Diagrammbeschriftungen. Für neue vollständig deutsche Berichte wählen Sie vor der Analyse **Deutsch** als KI-Antwortsprache und beim Export **Wie Analyse**. Bei älteren Ergebnissen ohne aufgezeichnete Sprache folgen Dokumentüberschriften der Oberfläche; die ursprüngliche Sprache wird nicht nachträglich behauptet.

### Standardanalyse

Aktivieren Sie im Anforderungsformular **Live-Vorschau beim Schreiben** und wählen Sie eine oder mehrere Teiltaxonomien. Schreiben Sie beispielsweise „Wir benötigen eine Gehaltsabrechnung“ und ersetzen Sie „Gehaltsabrechnung“ durch „E-Mail-Verwaltung“. Nach einer Schreibpause aktualisiert der Anwendungsserver anhand lokaler Katalogtreffer die Ansichten **Vorläufiger Entscheidungsbaum** und **Vorläufige Architekturbausteine**. Der Baum zeigt bis zu zwölf Treffer je gewählter Teiltaxonomie samt Pfad. Die Vorschau nennt das Verfahren. Solange lokale Vektoren fehlen, gleicht sie Katalogbegriffe ab. Mit verfügbaren Vektoren nutzt sie die ONNX-Ähnlichkeitssuche. Unter **Gemeinsame Begriffe in Teiltaxonomien** stehen unabhängig gefundene Einträge mit einem gemeinsamen Titelbegriff aus der Anforderung.

Wählen Sie in der **Live-Architektur** neben **Baum**, **Graph** und **Schichten** die Schaltfläche **Analyse starten**. Dafür benötigen Sie einen beschreibbaren Arbeitsbereich und ein generatives Modell im automatischen Modus. Die Prüfung ergänzt den sichtbaren Entwurf. Die Ansicht behält Auswahl und Zoom bei. **Bewertete Architektur ansehen** öffnet das separate Ergebnis, sofern der Lauf eine Architektur erzeugt hat.

1. Geben Sie Ihre Anforderung im Textbereich ein.
2. Wählen Sie die Teiltaxonomien und den vollständigen Modus oder **Nur Knotenbewertung**. Für einen automatischen hierarchischen Lauf bleibt **Interaktiver Modus** ausgeschaltet. [Analyseumfang und Fortschritt](#analysis-scope-and-progress)
3. Klicken Sie auf die Schaltfläche **Analyze with AI**.
4. Der Fortschritt erscheint im Analyse-Status direkt im Analysebereich. Sobald Ergebnisse eintreffen, zeigt der Taxonomiebaum im linken Panel farbcodierte Bewertungsbalken.
5. Nach Abschluss zeigt der Analyse-Status eine Zusammenfassung; die Export-Schaltflächen werden verfügbar.

![Bewerteter Zweig User Applications mit deterministischen Mock-Werten](../images/15-scored-taxonomy-tree.png)

### Neu beginnen, abbrechen und den Arbeitsentwurf speichern

Das Menü **Datei** enthält eindeutige Befehle für den Lebenszyklus der Ad-hoc-Analyse:

| Befehl | Wirkung | Was erhalten bleibt |
|---|---|---|
| **Neue Analyse** | Stoppt eine laufende Analyse, ersetzt den gemeinsamen Arbeitsentwurf durch einen leeren versionierten Stand, löscht Anforderungstext und alle abgeleiteten Ansichten und setzt den Fokus in das Textfeld. Enthält der Entwurf Arbeit, erscheint vorher eine Bestätigung. | Gespeicherte Projekte, Anforderungsversionen und bestätigte Relationen |
| **Laufende Analyse abbrechen** | Stoppt die aktuelle Streaming-Anfrage, den Copilot-Ablauf oder eine abgeleitete Analyseanfrage. | Anforderungstext und alle bereits empfangenen Ergebnisse |
| **Entwurf jetzt speichern** | Speichert Text, Bewertungen, Analyseoptionen und den abgeleiteten Arbeitsstand sofort, ohne auf das automatische Speichern zu warten. | Der vollständige aktuelle Arbeitsentwurf |

Derselbe Befehl **Abbrechen** steht während einer laufenden Verarbeitung direkt neben **Analyze with AI** und **Copilot** zur Verfügung. Abbrechen und Neu beginnen sind bewusst verschieden: Beim Abbrechen bleiben Text und Teilergebnisse erhalten; **Neue Analyse** leert den Arbeitsentwurf absichtlich.

Ein Arbeitsentwurf wird für denselben Benutzer und Workspace über Browser-Tabs und Geräte hinweg gemeinsam verwendet. **Neue Analyse** erzeugt deshalb einen ausdrücklich leeren, versionierten Stand, statt nur den lokalen Browserzustand zu löschen. Dadurch ist der Befehl wiederholbar und ein älterer Tab kann verworfenen Anforderungstext nicht unbemerkt wiederherstellen. Versucht ein veralteter Tab anschließend alte Inhalte zu speichern, kann weiterhin ein Konflikthinweis erscheinen; laden Sie den aktuellen Entwurf oder verwenden Sie bewusst **Datei → Neue Analyse**.

### Eine pausierte Ad-hoc-Copilot-Analyse fortsetzen

Scheitert eine Anbieterabfrage, pausiert der Lauf und zeigt die betroffene Frage im **Copilot**-Wiederherstellungsdialog. Bereits abgeschlossene Antworten und gültige Bewertungen bleiben gespeichert. Mit **Abfrage wiederholen und fortsetzen** wird genau diese Frage erneut gestellt; mit **Bereich offenlassen und fortfahren** bleiben ihre Knoten ungeklärt, während die übrige Arbeit weiterläuft. Ein erneuter Versuch kann eine weitere Anbieteranfrage auslösen. Bei ungewissem Ausgang weist der Dialog darauf hin, dass der Anbieter die vorige Anfrage bereits verarbeitet oder berechnet haben könnte. **Status aktualisieren** liest den gespeicherten Lauf ohne neue Anbieterabfrage. Nach einem Neuladen öffnen Sie den gespeicherten Lauf im selben Workspace und prüfen den Status, bevor Sie entscheiden.

Enthält ein älterer Entwurf abweichende lokale Evidenz, zeigt der Dialog diesen Unterschied an und bietet **Serverergebnis laden** an. Diese Auswahl ersetzt den lokalen Ergebnisstand durch das gespeicherte Serverergebnis ohne neue KI-Anfrage. Bis dahin bleibt Ihre lokale Evidenz sichtbar. JSON-Exporte behalten die Copilot-Befunde; Berichte unveränderter gespeicherter Analysen verwenden diese gespeicherten Befunde einschließlich teilweiser oder übersprungener Bewertungen.

Ein Teilergebnis kennzeichnet fehlgeschlagene, übersprungene und abhängige Knoten als **Nicht bewertet**. Unbekannt ist weder eine gemessene Null noch ein Beleg für fehlende Relevanz. Globale Lücken-, Muster- und Empfehlungsaussagen bleiben bis zur Bewertung der offenen Bereiche ungeklärt. **Lauf abbrechen** erhält abgeschlossene Ergebnisse; **Neue Analyse** leert den Arbeitsentwurf wie oben beschrieben. Dieser Dialog betrifft die Ad-hoc-Analyse; persistierte Projektanalysejobs haben eine eigene Wiederholungsfunktion im Job-Center.

<a id="root-relevance-clarification"></a>

### Relevante, ausgeschlossene und ungeklärte Wurzeln

Bei der generativen Wurzelbewertung unterscheidet die Analyse drei Ergebnisse:

| Ergebnis | Bedeutung | Anzeige und weiterer Ablauf |
|---|---|---|
| **Relevant** | Die Anforderung belegt einen funktionalen Beitrag dieses Bereichs. Auch ein benötigter vorhandener oder gemeinsam genutzter Dienst zählt. | Positiver Wert; passende Unterknoten werden weiter untersucht. |
| **Nicht relevant** | Die Anforderung und die Katalogbeschreibung belegen einen Ausschluss oder eine fehlende fachliche Übereinstimmung. | Explizit bewertete Null; dieser Zweig wird bei der hierarchischen Bewertung nicht vertieft. |
| **Klärung erforderlich** | Eine entscheidende Angabe fehlt, sodass Relevanz und Ausschluss noch nicht begründet werden können. | Kein Zahlenwert. Grund und Rückfrage stehen am Wurzelknoten; andere Bereiche werden weiter bewertet. |

Beispiel: Bei „Arbeitszeiterfassung“ kann offen sein, ob Geräte miteinander
kommunizieren müssen. Bei ausdrücklich vorgesehenen Online-Terminals ist die
benötigte Kommunikationsleistung relevant, auch wenn das vorhandene Netz sie
bereits erbringt. Die Analyse darf daraus keine bestimmte IP-Version, kein VPN
oder einen neu zu beschaffenden Netzdienst erfinden. Eine positive Bewertung
eines allgemeinen Dienstes bleibt erhalten, wenn keiner seiner spezielleren
Unterknoten durch die Anforderung belegt ist.

Eine fachliche Rückfrage ist kein technischer Anbieterfehler. Die Analyse bleibt
als Teilergebnis nutzbar; ein fehlerfreier Gesamtlauf ist dafür nicht erforderlich.
Ergänzen Sie eine tatsächlich fehlende Entscheidung in der Anforderung und
analysieren Sie den aktualisierten Text beziehungsweise die neue Version. Die
Wiederholung derselben unveränderten Frage löst die fachliche Unklarheit nicht
automatisch. Ein Wurzelwert allein bestätigt außerdem keine Architekturbeziehung;
deren Zielsuche kann weitere Taxonomiebereiche unabhängig von diesem Wert prüfen.

![CO mit „Klärung erforderlich“, vollständiger Rückfrage und erhaltenen Bewertungen anderer Bereiche](../images/root-relevance-clarification-de.png)

*Aufnahme aus der laufenden Anwendung: Das gespeicherte R0-Teilergebnis der
Produktdemo wurde exportiert und unverändert über den normalen Dateiimport
geladen. CO zeigt eine Rückfrage ohne Zahlenwert; BP 40 %, CR 45 % und UA 70 %
bleiben erhalten. Die Werte sind deklarierte Demoantworten.
[Screenshot direkt öffnen](../images/root-relevance-clarification-de.png) ·
[Quellstand und Bildnachweis](../images/documentation-screenshots.json).*

Beim Aufklappen eines bewerteten Zweigs werden die gespeicherten Bewertungen jeder dargestellten Ebene sichtbar:

> **Detailansicht** — Diese Mock-Analyse zeigt den Zweig User Applications bis Unified Communication Applications. Öffnen Sie die Erläuterung eines Knotens, um die gespeicherte Begründung zu prüfen.

![Aufgeklappter Zweig User Applications mit deterministischen Mock-Bewertungen](../images/35-scored-bp-tree-expanded.png)

### Interaktiver Modus

Ein neuer Arbeitsstand startet mit der vollständigen hierarchischen Analyse des ausgewählten Umfangs. Sie müssen die Teiltaxonomien nicht einzeln öffnen, um ihre Bewertung zu beginnen. Eine ausdrücklich gespeicherte Auswahl des interaktiven Modus bleibt erhalten.

Die Überschrift jeder Teiltaxonomie zeigt die vorhandene Bereichsrelevanz als Zahl und Farbe. Zusätzlich nennt sie die bereits bewerteten Einträge, die positiven Treffer und deren höchste Relevanz. Diese Zusammenfassung berücksichtigt auch geschlossene Zweige. Eine fehlende Bereichsbewertung und noch nicht bewertete Einträge sind ausdrücklich gekennzeichnet. Manuell geöffnete oder geschlossene Zweige und der ausgewählte Tab bleiben bei Ergebnisaktualisierungen erhalten.

Aktivieren Sie das **Interaktiver Modus**-Kontrollkästchen vor dem Analysestart, wenn Sie die Bewertung ausdrücklich Ebene für Ebene steuern möchten.

Im interaktiven Modus:

- Nach dem Start sind die noch nicht bewerteten Bereiche entsprechend gekennzeichnet.
- Öffnen Sie eine Teiltaxonomie, um ihre erste Ebene bewerten zu lassen.
- Öffnen Sie weitere Zweige, um die Bewertung ihrer Unterknoten anzufordern.
- Bereits gespeicherte Begründungen lassen sich ohne weitere Anbieteranfrage lesen.

Dieser Modus ist nützlich für sehr große Taxonomien oder wenn Sie sich auf einen Zweig konzentrieren möchten.

![Interaktiver Modus](../images/16-interactive-mode.png)

### Architekturansicht-Kontrollkästchen

Aktivieren Sie das **Architecture View**-Kontrollkästchen, bevor Sie die Analyse starten, um nach der Berechnung der Bewertungen zusätzlich eine Architekturansicht zu erstellen. Die Architekturansicht zeigt die für die Anforderung ausgewählten Elemente und Beziehungen. Prüfen Sie, ob eine Beziehung vorgeschlagen, importiert oder menschlich bestätigt ist; die Anzeige macht sie nicht zu einer freigegebenen Entscheidung. Siehe [Abschnitt 7](#7-architecture-view) für Details.

### Bewertungen und die Farblegende verstehen

Die Legende steht bei den Taxonomieergebnissen. In **Liste**, **Registerkarten**, **Sunburst** und **Baum** zeigen Farbfelder bei 0, 25, 50, 75 und 100 Prozent die Trefferstärke. Kräftigeres Grün bedeutet höhere Relevanz. Eine Bewertung von null ist mit 0 % beschriftet. Ein unbewerteter Knoten hat keinen Zahlenwert.

Im **Entscheidungsbaum** markieren Gold, Silber und Bronze die drei besten Treffer. Blau kennzeichnet weitere positive Treffer, Grau den Kontext. Die drei besten Treffer haben die dicksten Linien. Bei den übrigen Treffern steigt die Linienstärke mit der Bewertung des Zielknotens. In der **Zusammenfassung** steht die Farbe für die Teiltaxonomie, ein Stern für einen direkten Treffer und die Prozentzahl für dessen Relevanz.

![Kompakte Trefferlegende neben bewerteten Ergebnissen in der englischen Oberfläche](../images/17-match-legend-with-scores.png)

### Das Analyseprotokoll

Der einklappbare Abschnitt **Analyseprotokoll** zeichnet jeden Schritt des Bewertungsprozesses auf: welche LLM-Phasen ausgeführt wurden, wie viele Knoten bewertet wurden und eventuelle Warnungen. Klicken Sie auf die Protokollüberschrift, um ihn auf- oder zuzuklappen.

### Streaming-Fortschrittsanzeige

Während der Analyse (insbesondere im interaktiven Modus) zeigt der Analyse-Status Echtzeit-Fortschrittsmeldungen an. Jede Meldung entspricht einer Phase in der LLM-Verarbeitungspipeline:

| Phasenmeldung | Bedeutung |
|---|---|
| *„Stammtaxonomien werden analysiert…"* | Das LLM bewertet die Taxonomiekategorien der obersten Ebene |
| *„[Name] wird erweitert…"* | Das LLM untersucht die Unterknoten eines übereinstimmenden Knotens |
| *„Ebene N wird bewertet…"* | Das LLM verarbeitet Taxonomieknoten auf Tiefe N |
| *„Architekturansicht wird erstellt…"* | Die beziehungsbasierte Architekturansicht wird zusammengestellt |
| *„Analyse abgeschlossen"* | Der konfigurierte Arbeitsplan hat seinen gemeldeten Zustand erreicht; offene Arbeit und Umfang vor Aussagen zur Vollständigkeit prüfen |

Die Fortschrittsanzeige verwendet dieselben Knotenbalken und Kennzahlen von der Bewertung bis zur Relationssuche. Deren Farben zeigen zusätzlich abgeschlossene und ungeklärte Quellenprüfungen; der Relations-Gesamtbalken zählt die einzelnen Suchaufträge. Verteilte Blattprozente sind kein Relationsabschluss. Die [Erklärung der Kennzahlen](#analysis-scope-and-progress) beschreibt diese unterschiedlichen Bezugsgrößen.

### Fehlerbehandlung während der Analyse

Wenn das LLM während der Analyse auf einen Fehler stößt, behandelt die Anwendung dies elegant:

| Fehler | Was Sie sehen | Was zu tun ist |
|---|---|---|
| **Verbindungs-Timeout** | Status zeigt „LLM-Verbindung abgelaufen" mit Teilergebnissen | Erneut versuchen — der LLM-Server kann vorübergehend überlastet sein |
| **Ratenlimit (HTTP 429)** | Status zeigt „Ratenlimit überschritten" | Nach der im Antwort-Header `Retry-After` angegebenen Sekundenzahl erneut versuchen |
| **Ungültiger API-Schlüssel** | Status zeigt „Authentifizierung fehlgeschlagen" | Überprüfen Sie Ihren API-Schlüssel in den Umgebungsvariablen |
| **Teilweiser Fehler** | Einige Stämme wurden bewertet, andere zeigen Warnungen | Überprüfen Sie die Warnungen im Analyseprotokoll; Bewertungen für abgeschlossene Stämme sind weiterhin gültig |

Teilergebnisse werden nach Möglichkeit beibehalten — wenn 7 der 8 Katalogwurzeln vor einem Timeout bewertet wurden, werden diese Bewertungen angezeigt und nur die fehlgeschlagenen Stämme werden mit Warnungen gekennzeichnet.

Das eingehende LLM-Kontingent gilt je stabiler authentifizierter Identität und Anwendungsinstanz, getrennt von Anbieterquoten und Brute-Force-Sperren für Anmeldung/WebDAV. Beachten Sie den Antwort-Header `Retry-After` statt einer pauschalen Wartezeit und geben Sie in Fehlerberichten keine API-Schlüssel weiter.

### Sichtbarkeit der Export-Schaltflächen

Gespeicherte Analysebewertungen schalten die bewertungsabhängige Exportgruppe frei, einschließlich gespeicherter Nullwerte. Die angebotenen Formate hängen von den installierten Fähigkeiten und den jeweils benötigten Daten ab; architekturspezifische Downloads benötigen zusätzlich eine aktuelle Architecture View mit Elementen. Ohne gespeicherte Bewertungen zeigen bewertungsabhängige Exporte **„📋 Analyze first to enable exports"**. Unter **Architektur → Export** ist **📤 Bewertungen laden** auch ohne vorhandene Bewertungen verfügbar und kann eine frühere Analyse wiederherstellen.

---

<a id="5-exploring-the-taxonomy"></a>
<a id="guide-section-5"></a>
## 5. Die Taxonomie erkunden

Das linke Panel zeigt die Taxonomie in sechs verschiedenen Ansichten. Wechseln Sie zwischen ihnen mit den Schaltflächen oben: **📋 List | 📑 Tabs | 🔆 Sunburst | 🌳 Tree | 🏆 Decision | 📋 Summary**.

### Teiltaxonomien und Katalogeinträge

Eine Teiltaxonomie wie **BP – Business Processes** oder **BR – Business Roles** bildet einen Bereich. In Liste und Registerkarten erscheint sie als Gruppenüberschrift; der eigentliche Baum beginnt mit dem Originaleintrag, beispielsweise **BP-1000** oder **BR-1000**. In den Taxonomiediagrammen kennzeichnet ein Bereichslabel die Teiltaxonomie, ohne einen zusätzlichen Katalogknoten zu zeichnen. Eine leere Teiltaxonomie zeigt einen Hinweis auf die fehlenden Katalogeinträge.

Die Bewertung eines Bereichs steht gesondert als **Bereichsrelevanz** an seiner Überschrift. Sie nimmt nicht an der Bestenliste und den Rangmarkierungen der Entscheidungskarte teil. Originale Oberknoten wie BP-1000 bleiben reguläre Katalogeinträge und können dort erscheinen. In Liste und Registerkarten können Sie die Gruppenüberschrift auf- und zuklappen; im interaktiven Analysemodus startet das erstmalige Öffnen weiterhin die Bewertung der unmittelbar darunterliegenden Einträge.

DOT- und Mermaid-Baumexporte stellen die Bereiche als Gruppen dar. Der CSV-Export erhält ihre Werte, lässt ihren Rang leer und kennzeichnet sie in der Spalte `TaxonomyContainer` mit `true`. Bei Originaleinträgen steht dort `false`; bei Codes, die im geladenen Katalog fehlen, bleibt die Kennzeichnung leer. Gespeicherte Analysen und JSON-Nachweise behalten die vollständige Hierarchie und die aufgezeichneten Bewertungen.

<a id="taxonomy-view-list"></a>
### Listenansicht (Standard)

Die Standardansicht zeigt alle Taxonomieknoten als flache, eingerückte Liste. Jede Zeile enthält den Knotennamen, seinen Code und — nach der Analyse — einen Bewertungsbalken und Prozentsatz.

- Klicken Sie auf einen beliebigen Knotennamen, um dessen Unterknoten auf- oder zuzuklappen.
- Verwenden Sie **Expand All**, um den gesamten Baum zu öffnen, oder **Collapse All**, um ihn zu schließen.
- Schalten Sie den **Descriptions**-Umschalter um, um den Beschreibungstext unter jedem Knotennamen ein- oder auszublenden.

![Listenansicht mit sichtbaren Beschreibungen](../images/09-list-view-descriptions.png)

<a id="taxonomy-view-tabs"></a>
### Registerkartenansicht

Die Registerkartenansicht gruppiert Taxonomieknoten unter Registerkarten-Überschriften für jede Kategorie der obersten Ebene. Klicken Sie auf eine Registerkarte, um nur die Knoten in diesem Zweig anzuzeigen.

![Registerkartenansicht](../images/05-tabs-view.png)

<a id="taxonomy-view-sunburst"></a>
### Sunburst-Ansicht

Die Sunburst-Ansicht stellt die Taxonomie als radiales Sunburst-Diagramm dar, bei dem das Zentrum der Stamm ist und jeder Ring eine tiefere Ebene darstellt. Nach der Analyse werden die Segmente entsprechend ihrer Bewertung eingefärbt.

- Fahren Sie mit der Maus über ein Segment, um den Knotennamen und die Bewertung zu sehen.
- Klicken Sie auf ein Segment, um in diesen Teilbaum hineinzuzoomen.

![Sunburst-Ansicht](../images/06-sunburst-view.png)

Nach Durchführung einer Analyse zeigt das Sunburst-Diagramm Heatmap-Farbverläufe an, die die Bewertungen widerspiegeln:

![Bewertete Sunburst-Ansicht](../images/39-scored-sunburst.png)

Liste, Registerkarten, Sunburst, Baum, Entscheidungskarte und Zusammenfassung verwenden dieselbe Relevanzauswahl. **Alle Knoten** zeigt die verfügbare Ansicht; **0-Relevanz ausblenden** entfernt gemessene Nullwerte und erhält unbekannte oder ausstehende Bewertungen; **Bewertung > 0** zeigt positive Treffer mit ihren übergeordneten Pfaden. Die Auswahl gilt auch für den Diagrammdruck. Ein zur Orientierung erhaltener Elternknoten ist kein zusätzlicher positiver Treffer. Die gespeicherten Bewertungen und der vollständige Katalog bleiben erhalten. Bei der ausdrücklichen Auswahl eines ausgeblendeten Suchtreffers wechselt die Ansicht zu **Alle Knoten**, damit das Suchziel erreichbar ist. Eine neue manuelle Bewertung beginnt ebenfalls mit allen Knoten.

Während einer laufenden Analyse behalten Sunburst, Baum und Entscheidungskarte ihren Ausschnitt: Zoom, Verschiebung, Scrollposition und manuell geöffnete oder geschlossene Zweige werden bei neuen Ergebnissen wiederhergestellt. Sunburst merkt sich den geöffneten Teilbaum. Jede Ansicht und jede im Baum ausgewählte Teiltaxonomie hat ihren eigenen Zustand; auch ein Wechsel zwischen SVG- und Canvas-Darstellung erhält ihn. Wenn ein Filter den ausgewählten Knoten entfernt, wird ein noch sichtbarer Elternknoten verwendet. **Diagramm einpassen** und **Zoom zurücksetzen** ändern den Ausschnitt ausdrücklich. Eine neue Analyse oder ein neu geladener Anforderungsentwurf beginnt mit einem neuen Ansichtszustand.

<a id="taxonomy-view-tree"></a>
### Baumansicht

**Nur relevante Knoten (> 0)** ist direkt in der Diagrammleiste verfügbar und wirkt auf Ansicht und Druck. Der gemeinsame Relevanzfilter bietet zusätzlich die Unterscheidung zwischen Nullwerten und noch unbekannten Bewertungen.

Die Baumansicht stellt die Taxonomie als interaktives Knoten-Verbindungs-Diagramm dar. Verwenden Sie das **Taxonomy root selector**-Dropdown, um auszuwählen, welcher Stamm angezeigt werden soll, wenn es mehrere Taxonomiestämme gibt.

Baum und Entscheidungskarte bieten **Alles ausklappen** und **Alles zuklappen**. **Begründung** zeigt den vollständigen gespeicherten Text des ausgewählten Knotens. **Diagramm drucken** enthält die vollständige ausgewählte Teiltaxonomie mit dem aktuellen Relevanzfilter, einschließlich zugeklappter und außerhalb des Bildschirms liegender Zweige. Prozentzahlen bleiben sichtbar; nummerierte Verweise führen zu den vollständigen Begründungen im Druck. **Drucklayout** und **Papierformat** sind getrennte Einstellungen, wie im folgenden Abschnitt beschrieben. Auch große, als Canvas dargestellte Bäume werden als vollständige Vektorgrafiken gedruckt.

![Baumansicht](../images/07-tree-view.png)

<a id="taxonomy-view-decision"></a>
### Entscheidungskarten-Ansicht

Die Entscheidungskarte zeigt das Ergebnis für den geprüften Anforderungstext. Bei einer numerischen Analyse können Sie nach Relevanz filtern. Bei einer Kandidatenprüfung zeigt **Prüfergebnisse** die ausgewerteten Katalogknoten mit ihren Pfaden. **Mit Beitrag** führt zu den fachlichen Beiträgen, **Offene Quellenfragen** zu den Rückfragen an einen geprüften Kandidaten. Offene Fragen zu einer Beziehung finden Sie unter **Offene Prüfungen und Entscheidungsfragen**. Die Elternknoten helfen beim Einordnen. Die Begründung am geprüften Knoten enthält die vorliegenden Zitate und Bedingungen. Ein fachlicher Querverweis benennt Richtung und Art einer Beziehung, beispielsweise welcher Prozess einen Bericht erzeugt.

**Begründungen in der Live-Architektur**

**Direkt** bezeichnet einen Treffer der lokalen Suche. **Indirekt** kennzeichnet einen Vorschlag aus einem Baustein oder einer vorbereiteten Beziehung. Über **Indirekte Treffer anzeigen** können Sie diese Ergänzungen ausblenden. Der lokale Trefferwert bleibt von der fachlichen Prüfung getrennt.

Zeigen Sie mit der Maus auf eine Karte oder Verbindung. Für die vollständigen Angaben wählen Sie die Karte oder Verbindung per Klick, Touch oder Eingabetaste und öffnen **Begründung für …** unter dem Diagramm. In Baum und Schichten öffnen Sie **Begründung** am Element. Die Detailansicht nennt Herkunft, Begründung, Textstellen, Bedingungen und offene Fragen, soweit sie vorliegen.

Öffnen Sie in **Baum** oder **Schichten** den Abschnitt **Beziehungen und Belege**. Unter **Beziehungen im Entwurf** finden Sie die Begründung zur jeweiligen Verbindung. Eine Prüfung kann auch neue Verbindungen ergänzen. Der Pfeil zeigt die Richtung. Haben Katalog und Analyse dieselbe Verbindung ermittelt, stehen beide Belege unter einer gemeinsamen Begründung. Sie können diese beim Wechsel der Ansicht geöffnet lassen.

Während der Prüfung kennzeichnet „…“ einen Zwischenstand. In der vollständigen Analyse können neue geprüfte Beziehungen zwischen angezeigten Elementen hinzukommen. Eine gestrichelte Verbindung ist eine vorbereitete Hypothese. Eine hervorgehobene Verbindung enthält einen Nachweis aus der Anforderungsprüfung. Unter **Bedingungen** erscheinen auch Beziehungen, die allein von einer Katalogbedingung abhängen. Die Begründung zeigt den Prüfstatus, den Textbeleg und die zugehörige Hypothese. Der Abschlussbericht ersetzt die Zwischenstände. Die Arbeitsarchitektur bleibt unverändert.

**Geprüften Entscheidungsbaum öffnen** wechselt aus der Live-Vorschau in den Entscheidungsbaum für diese Fassung. Sie können Live auch am Schalter ausschalten. Wenn Sie anschließend den Wortlaut ändern, gehören die bisherigen Prüfungsergebnisse weiterhin zur vorherigen Fassung. Starten Sie für den geänderten Text eine Detailprüfung, um neue Begründungen zu erhalten.

Die Teiltaxonomien stehen in getrennten Bereichen. Der Abstand berücksichtigt die vollständigen umgebrochenen Knotenbezeichnungen und bleibt beim Auf- und Zuklappen erhalten. Über **Begründung** am Knoten öffnen Sie die gespeicherte Analysebegründung und die getrennt beschriftete Katalogbeschreibung. Die Aktion funktioniert auch per Tastatur und auf Touchscreens; **Schließen** oder Escape führt zum Knoten zurück.

Bereits vorhandene Analysebegründungen werden zusammen mit den laufenden Bewertungen übertragen. Eine später eintreffende Begründung aktualisiert die Ansicht auch dann, wenn der Zahlenwert gleich bleibt. Wenn im laufenden Ergebnis noch keine Begründung enthalten ist, sagt der Dialog dies ausdrücklich. **Für diese Bewertung wurde keine Begründung gespeichert** bezeichnet fehlende Begründungen in abgeschlossenen oder importierten Ergebnissen. Das Öffnen des Dialogs erzeugt keine neue KI-Abfrage und ergänzt keine erfundenen Texte.

Mit **Diagramm drucken** öffnen Sie eine eigene Druckansicht. Sie enthält die mit dem Relevanzfilter ausgewählten Zweige, unabhängig von Zoom und zugeklappten Bildschirmzweigen. Es gibt drei Drucklayouts:

- **A4-Seiten** verteilt umfangreiche Bäume auf lesbare A4-Seiten im Querformat. Überschriften und Verweise auf fortgesetzte Verbindungen erhalten die Orientierung.
- **Ein großes Blatt** setzt alle ausgewählten Teiltaxonomien mit durchgehenden Eltern-Kind-Verbindungen auf ein Blatt.
- **Ein Blatt je Teiltaxonomie** erzeugt für jeden ausgewählten Bereich ein eigenes Blatt. Ausgefilterte Bereiche erhalten keine leere Seite.

Die Entscheidungskarte beginnt mit **Ein Blatt je Teiltaxonomie** und **A1**. Für die beiden Ganzblattlayouts wählen Sie unter **Papierformat** A4, A3, A2, A1 oder A0. Ausrichtung und Skalierung richten sich nach dem vollständigen Inhalt. Die Einstellung bleibt bei Ergebnisaktualisierungen erhalten. Alle Layouts enthalten Prozentwerte und vollständige gespeicherte Begründungen der ausgewählten Knoten. Bei sehr umfangreichen Bäumen bieten ein größeres Papierformat oder A4-Teilseiten mehr Platz für lesbare Schrift.

![Druckoptionen der Entscheidungskarte für ein Blatt je Teiltaxonomie in A0](../images/diagram-print-controls-de.png)

*Anwendungsaufnahme nach einer deterministischen Mock-Analyse in der Entscheidungsansicht. [Aufnahmequelle](../images/documentation-screenshots.json); [Prüfumfang](../testing/stable-diagrams-and-print.md).*

Wählen Sie im Browser einen Drucker mit passendem Papierformat oder **Als PDF speichern**. Die Druckansicht legt die tatsächlichen Blattabmessungen fest, beispielsweise 594 × 841 mm für A1 und 841 × 1189 mm für A0; der Druckdialog darf diese Vorgabe nicht auf A4 überschreiben. Die Bildschirmansicht und gespeicherten Ergebnisse werden durch den Druck nicht verändert. Falls der Browser das Druckfenster blockiert, erlauben Sie Pop-ups für diese Anwendung und wählen Sie **Diagramm drucken** erneut.

![Entscheidungskarten-Ansicht (bewertet)](../images/69-decision-map-scored.png)

> **Hinweis:** Vor dem Ausführen einer Analyse zeigt die Entscheidungskarte einen leeren Zustand, der Sie auffordert, zuerst eine Analyse durchzuführen.
>
> ![Entscheidungskarte — leerer Zustand](../images/08-decision-map-view.png)

<a id="taxonomy-view-summary"></a>
### Zusammenfassungsansicht (📋 Summary)

Die Zusammenfassungsansicht erscheint automatisch nach Durchführung einer Analyse mit aktiviertem **Architecture View**-Kontrollkästchen. Sie präsentiert einen geschichteten Architekturüberblick Ihrer Analyseergebnisse, gruppiert nach Taxonomiekategorie:

- **🔵 Fähigkeiten** — Fähigkeitsknoten der obersten Ebene
- **🟢 Geschäftsprozesse / Geschäftsrollen** — Operative Prozesse und organisatorische Rollen
- **🟠 Dienste** — Kern-, COI- und allgemeine Dienstknoten
- **🟣 Anwendungen** — Benutzerorientierte Anwendungselemente
- **🔷 Informationsprodukte** — Daten- und Informationsartefakte
- **🔴 Kommunikationsdienste** — Netzwerk- und Kommunikationsinfrastruktur

Jedes Element zeigt seinen Knotencode, Namen, Relevanzprozentsatz und eine Ankermarkierung (★), wenn es eine direkte Übereinstimmung war. Pfeile zwischen den Schichten zeigen die vorherrschenden Beziehungstypen an (z. B. SUPPORTS, REALIZES).

**Durch Klicken auf ein Element** in der Zusammenfassungsansicht wird zur Listenansicht gewechselt und zu diesem Knoten gescrollt, wobei er kurz hervorgehoben wird.

Die Summary-Schaltfläche erscheint im Ansichtsumschalter erst nach einer erfolgreichen Analyse mit aktivierter Architekturansicht.

### Zwischen Ansichten wechseln

Klicken Sie jederzeit auf eine der Ansichtsumschalter-Schaltflächen (📋 List | 📑 Tabs | 🔆 Sunburst | 🌳 Tree | 🏆 Decision | 📋 Summary). Ihre Analysebewertungen bleiben beim Ansichtswechsel erhalten.

### Alle auf-/zuklappen verwenden

Die **Expand All**- und **Collapse All**-Schaltflächen sind nur in Ansichten aktiv, die hierarchisches Auf- und Zuklappen unterstützen (Liste und Registerkarten). Sie öffnen oder schließen alle Knoten gleichzeitig.

### Beschreibungen ein-/ausblenden

Der **Descriptions**-Umschalter (oberhalb des Baums, unterhalb der Ansichtsschaltflächen) steuert, ob der Beschreibungstext unter jedem Knotennamen angezeigt wird. Schalten Sie ihn ein, um zu lesen, was jedes Taxonomieelement abdeckt; schalten Sie ihn aus für eine kompaktere Ansicht.

---

<a id="6-working-with-analysis-results"></a>
<a id="guide-section-6"></a>
## 6. Arbeiten mit Analyseergebnissen

### Die Bewertungsfarben lesen

Nach der Analyse zeigen bewertete Knoten Bewertungsbalken. Nicht ausgewählte, nicht besuchte und ungeklärte Knoten sind anhand ihres gespeicherten Status zu lesen, nicht allein anhand der Farbe. Beziehen Sie sich auf die **Match Legend** im rechten Panel:

- **Keine Farbe** — Status prüfen: Eine gültige Nullbewertung ist etwas anderes als ein nicht besuchter, nicht ausgewählter oder fehlgeschlagener Bewertungsschritt.
- **Helles Grün → dunkles Grün** — zunehmende Relevanz.
- **Kräftiges/volles Grün** — maximale Relevanz.

Nutzen Sie die Farbe zur Orientierung und prüfen Sie Begründung, Bewertungsstatus und Hierarchie. Kindgewichte können ein Elternbudget aufteilen; kleine absolute Gewichte dürfen nicht automatisch verworfen werden.

### Eine Blattbegründung anfordern (📋-Schaltfläche)

Für jeden Blattknoten (einen Knoten ohne Unterknoten) mit einer Bewertung größer Null können Sie die KI bitten, in verständlichem Englisch zu erklären, **warum** dieser Knoten mit Ihrer Anforderung übereinstimmt.

1. Finden Sie den Knoten im Taxonomiebaum.
2. Klicken Sie auf die **📋**-Schaltfläche in der Zeile dieses Knotens.
3. Ein **Leaf Justification Modal** öffnet sich und zeigt die LLM-generierte Erklärung an.
4. Lesen Sie die Erklärung und schließen Sie das Modal, wenn Sie fertig sind.

![Blattbegründungs-Modal](../images/18-leaf-justification-modal.png)

### Warnung bei veralteten Ergebnissen

Wenn Sie Ihren Anforderungstext nach einer abgeschlossenen Analyse bearbeiten, erkennt die Anwendung, dass die angezeigten Bewertungen nicht mehr zum aktuellen Text passen, und zeigt eine **Warnung bei veralteten Ergebnissen** an:

1. Der **Textbereich** erhält einen **gelben Rahmen** mit einem sanften gelben Leuchten.
2. Eine **Warnmeldung** erscheint im Statusbereich: *„⚠️ Der Geschäftstext wurde geändert — vorherige Ergebnisse sind nicht mehr gültig."*
3. Eine **Reset Results**-Schaltfläche erscheint, mit der Sie die veralteten Bewertungen löschen können.

Die Warnung wird nach einer 300-ms-Verzögerung (Debounce) ausgelöst, wenn Sie im Geschäftstext-Bereich tippen — sie wird nicht sofort ausgelöst, um Flackern zu vermeiden.

**Um die Warnung zu beheben:**
- Klicken Sie auf **Reset Results**, um die alten Bewertungen zu löschen, und führen Sie dann die Analyse erneut durch, oder
- Klicken Sie erneut auf **Analyze with AI**, um die veralteten Bewertungen durch frische Ergebnisse zu ersetzen.

![Warnung bei veralteten Ergebnissen](../images/19-stale-results-warning.png)

---

<a id="7-architecture-view"></a>
<a id="guide-section-7"></a>
## 7. Architekturansicht — Anforderungs-Wirkungsanalyse

**Architektur** hat einen gemeinsamen Eintrag in der Hauptnavigation. Unter
**Angezeigte Architektur** wählen Sie die Quelle:

| Quelle | Zweck und verfügbare Arbeit |
|---|---|
| **Aktuelle Analyse** | Die Architektur des aktuellen Analyseergebnisses untersuchen; Analysetext, Diagrammvarianten, Detailansichten und Analyseexporte behalten. |
| **Gespeicherter Analysezustand** | Einen unveränderlichen Snapshot mit seiner Anforderungsversion und Herkunft prüfen, mit der Lupe untersuchen, drucken oder exakt diesen Stand exportieren. |
| **Arbeitsarchitektur** | Elemente, Beziehungen und Pakete mit Vorschau und Annahme bearbeiten; Änderungen zurücknehmen, Checkpoints erstellen und historische Stände prüfen. |

Die Lupe untersucht die angezeigte Quelle im selben Bereich. Gespeicherte Analysen
werden dadurch nicht verändert. Eine Übernahme in die Arbeitsarchitektur bleibt
ausdrücklich an eine geprüfte Vorschau gebunden. Eingaben und zurückgestellte
Entwürfe bleiben beim Wechsel der Ansicht erhalten. Bestehende Editor- und
Workbench-Links öffnen diesen gemeinsamen Bereich mit ihren exakten Quellenangaben.
Siehe [Architektureditor und Lupe](ARCHITECTURE_EDITOR.md).

Für Verwaltungsanforderungen lassen sich **Verwaltungsquellen** und **C3-Teilarchitekturen** einzeln zuschalten. Im Quellenbaum sind Ebene, Herausgeber, Art und Fassung eines Eintrags sichtbar. In der Live-Vorschau öffnet **Vorgeschlagene C3-Teilarchitektur** die zum Anforderungstext passenden C3-Teilnehmer. Die Detailprüfung verfolgt die Belege weiter. Eine verbindliche ADMBw-Lieferung für C1–S1 und R7 lässt sich im Architekturauftrag festlegen. [Bedienung, Fallvergleich und Beispieldateien](../testing/administrative-architecture/README.md)

Mit **Wiederverwendbare C3-Teilarchitekturen prüfen** vergleicht Taxonomy den Anforderungstext mit vier hinterlegten Mustern. Taxonomy erkennt Antrag und Entscheidung, Nachweisabruf und Zuordnung, Angebote an die Warteliste sowie verbindliche Ressourcenbuchungen. Öffnen Sie den passenden Vorschlag. Neben jeder Rolle stehen der Befund und, soweit vorhanden, die Textstelle. **Im Anforderungstext zeigen** markiert genau diese Stelle im Eingabefeld. Bei Katalogkandidaten sehen Sie Bezeichnung und C3-Kennung. Über **Editierbares Referenzmodell herunterladen (ArchiMate-XML)** erhalten Sie eine eigene Sicht mit Elementen und gerichteten Beziehungen. Im Integrationsimport können Sie die Übernahme in Ihren Arbeitsbereich prüfen. Prüfen Sie insbesondere widerrufene oder offengelassene Schritte, bevor Sie Kandidaten in der vertieften Analyse bewerten. [Katalog, Beispiele und Prüfergebnisse](../testing/fragment-reuse/README.md)

Arbeitskopien sind zunächst privat. Ihre Eigentümerin oder ihr Eigentümer kann
[gemeinsames Bearbeiten freigeben](ARCHITECTURE_EDITOR.md#shared-editing) und den
genauen Link mit berechtigten Mitwirkenden teilen.

Die **Aktuelle Analyse** zeigt ausgewählte Elemente und Beziehungen für die
analysierte Anforderung. Prüfen Sie, ob eine Beziehung abgeleitet, importiert oder
menschlich bestätigt ist; ihre Anzeige allein bedeutet keine angenommene
Entscheidung. Die **Anforderungs-Wirkungsanalyse** visualisiert die relevanten
Architekturelemente nach Schichten.

### Das Architekturansicht-Kontrollkästchen aktivieren

Aktivieren Sie vor der Analyse das **Architecture View**-Kontrollkästchen in der Business Requirement Analysis Karte. Nach Abschluss der Analyse erscheint die **Anforderungs-Wirkungsanalyse** im rechten Panel.

### Was in der Wirkungsanalyse erscheint

Das Panel zeigt drei Bereiche:

| Bereich | Inhalt |
|---|---|
| **Impact Summary Bar** | Eine kompakte KPI-Zeile: direkte Treffer, betroffene Elemente, Beziehungen, Schichten und Änderungs-Hotspots |
| **Richtlinien-Titel & Legende** | Ein Titel, der die aktive Diagrammrichtlinie anzeigt (z. B. „Architektur-Wirkungsansicht"), sowie kleine Regel-Badges, die aktive Filter beschreiben (z. B. „Wurzelknoten unterdrückt"). Diese Anzeige aktualisiert sich automatisch, wenn die `diagram.policy`-Einstellung geändert wird. |
| **Interaktiver Auswirkungsgraph** | Eine stabile, nach Architekturebenen geordnete Standardansicht mit lesbaren Elementkarten, Suche, Kontextfilter, Fokusmodus, Zoom und Detailbereich. Umschalten auf „🏗️ Layer View" für die kompakte Swimlane-Darstellung. |
| **Detail-Tabellen** | Aufklappbare Tabellen mit allen Elementen und Beziehungen samt vollständigen Metadaten (über die 📋-Zusammenfassungszeile aufklappbar) |

### Die Visualisierung verstehen

Die Hauptvisualisierung ist ein **stabiler, nach Architekturebenen geordneter Auswirkungsgraph**. Fähigkeiten, Prozesse, Dienste, Anwendungen, Informationsprodukte und Kommunikationsdienste bleiben bei jedem Aufruf in denselben Spalten. Dadurch lassen sich Ergebnisstände vergleichen und Beziehungspfade verfolgen.

- **Elementkarten** zeigen Knotencode, verständliche Bezeichnung, Relevanz, Architekturebene sowie direkten Treffer oder Beziehungsschritt. Lange Bezeichnungen werden lesbar umgebrochen.
- **★ Direkte Treffer** haben einen hervorgehobenen Rahmen und stehen innerhalb ihrer Ebene zuerst. Dies sind die Elemente, welche die Analyse unmittelbar aus der Anforderung abgeleitet hat.
- **⚠️ Hotspots** kennzeichnen Elemente mit hoher Änderungswirkung, etwa gemeinsam genutzte Abhängigkeiten oder direkte Treffer mit mehreren ausgehenden Beziehungen.
- **Gerichtete Verbindungen** zeigen Quelle, Ziel und Beziehungstyp. Wenn Sie ein Element auswählen, werden dessen verbundene Pfade hervorgehoben und nicht zugehörige Elemente zurückgenommen.
- Öffnen Sie die **Architektur-Lupe** direkt am Diagramm, um ein ausgewähltes Element zu untersuchen. Das Kontrollkästchen daneben aktiviert die Untersuchung beim Überfahren mit der Maus.
- Mit der **Suche** finden Sie Elemente anhand von Code, Bezeichnung oder Ebene. Drücken Sie die Eingabetaste, um zum ersten Treffer zu springen.
- Der Schalter **Kontextknoten** blendet propagierte Elemente ein oder aus. Direkte Treffer bleiben sichtbar.
- Wechseln Sie zwischen **Übersicht** und **Fokus**. Der Fokusmodus zeigt das ausgewählte Element mit seinen direkten Nachbarn; ein Doppelklick auf eine Karte aktiviert ihn ebenfalls. **Fokus aufheben** in der Werkzeugleiste oder den Elementdetails stellt die Übersicht wieder her und erhält das ausgewählte Element sowie die übrigen Filter.
- Nutzen Sie **Einpassen**, **Zoom**, Verschieben der Zeichenfläche und **Vollbild**, um kleine oder umfangreiche Ergebnisse zu untersuchen. Beim ersten Anzeigen wird der vollständige Graph in die Zeichenfläche eingepasst. Responsive Größenänderungen wiederholen dies, bis Sie manuell zoomen oder verschieben; mit **Einpassen** stellen Sie anschließend die vollständige Übersicht wieder her.
- **Klicken** Sie auf eine Elementkarte oder Verbindung, um im Detailbereich Relevanz, Entfernung, Begründung und verbundene Elemente anzuzeigen. Von dort können Sie das Element im Graph Explorer öffnen.
- Wechseln Sie zu **„🏗️ Layer View"** für die kompakte Swimlane-Darstellung nach Architekturebene.

Einen persistierten Stand zeigt die [Architektur-Workbench](COPILOT_AUTOPILOT.md#persistierte-architektur-workbench).

---

<a id="8-using-the-graph-explorer"></a>
<a id="guide-section-8"></a>
## 8. Den Graph Explorer verwenden

Graph-Ergebnisse sind durch gespeicherte Beziehungen, ausgewählte Typen, Berechtigungen und Suchgrenzen begrenzt. Sie zeigen mögliche Auswirkungen zur Prüfung, nicht jede reale Abhängigkeit.

Der Graph Explorer verfolgt gespeicherte Beziehungen im primären Katalog um einen ausgewählten Knoten. Seine Abhängigkeitsabfragen berücksichtigen `SUPPORTS`, `REALIZES` und `USES`. Die Ergebnisüberschrift kennzeichnet die Knotenabfrage beziehungsweise die Auswirkungsabfrage anhand der aktuellen Anforderungsbewertungen und nennt die Katalogquelle. Eine neue Abfrage ersetzt das vorherige Ergebnis. Den Architekturentwurf der aktuellen Analyse prüfen Sie in der Architekturansicht; das ist ein gesondertes Ergebnis.

### Einen Knoten auswählen

Öffnen Sie **Werkzeuge → Graph Explorer**, um den Graph Explorer anzuzeigen.

1. Öffnen Sie an einem Taxonomieknoten die Knotenaktionen und wählen Sie **Graph**, oder wählen Sie **Im Graph Explorer öffnen** in den Elementdetails der Architekturansicht. Die Anwendung wechselt zum Register **Graph**, füllt und fokussiert **Knoten-Code** und startet sofort eine **Vorgelagerte Elemente (Upstream)**-Abfrage für diesen Knoten. Das Ergebnis beziehungsweise die Lade-, Leer- oder Fehlermeldung erscheint im sichtbaren Panel.

2. Alternativ geben Sie einen Code direkt in **Knoten-Code** ein und wählen **Vorgelagerte Elemente (Upstream)**, **Nachgelagerte Elemente (Downstream)**, **Ausfallauswirkung** oder **Erweiterte Auswirkung**. Bei leerem Code erscheint ein Hinweis. Lehnt der Server den Code ab, geben Sie einen gültigen Katalogcode ein und wiederholen Sie die Abfrage.
3. Begrenzen Sie mit **Max. Sprünge** die Suchtiefe (1–5; Standard: 2) und starten Sie die gewünschte Abfrage erneut. Das Ändern des Werts allein aktualisiert das Ergebnis nicht.

Die Knotenauswahl links in Liste, Reitern, Sunburst, Baum, Entscheidungsansicht oder Zusammenfassung aktualisiert auch den geöffneten Graph Explorer. Abfragerichtung (Upstream, Downstream, Ausfallauswirkung oder erweiterte Auswirkung) und Hop-Tiefe bleiben erhalten; der Tastaturfokus bleibt links. Ist Graph ausgeblendet, wird die Auswahl vorgemerkt und erst beim Öffnen abgefragt.

Eine neue Abfrage ersetzt das vorherige Ergebnis. Eine verspätete Antwort auf eine ältere Abfrage überschreibt die aktuelle Auswahl nicht. Ein leeres Ergebnis bedeutet, dass innerhalb des gewählten Umfangs keine passenden gespeicherten Beziehungen zurückgegeben wurden. Ein Fehler wird getrennt angezeigt und belegt nicht, dass keine Abhängigkeiten bestehen.

![Graph-Einstieg — sichtbares Upstream-Ergebnis für BP-1000](../images/graph-entry-current-de.png)

*Nach **Graph** am Knoten `BP-1000` ist dessen Upstream-Ergebnis sichtbar. In diesem Beispiel wurden keine verbundenen Elemente zurückgegeben. [Quellstand und Bildnachweis](../images/documentation-screenshots.json).*

### Upstream-Abfrage — „Was speist diesen Knoten?"

Klicken Sie auf **⬆️ Vorgelagerte Elemente**, um alle Knoten zu finden, die in den ausgewählten Knoten einfließen: die Knoten, von denen er abhängt oder die ihn realisieren. Das Ergebnis bietet Graph- und Tabellenansichten mit den zurückgegebenen Knoten, Beziehungen und Informationen zur Traversierung.

### Downstream-Abfrage — „Was hängt davon ab?"

Klicken Sie auf **⬇️ Nachgelagerte Elemente**, um alle Knoten zu finden, die vom ausgewählten Knoten abhängen.

### Ausfallauswirkungs-Abfrage — „Was fällt aus, wenn dies ausfällt?"

Klicken Sie auf **⚠️ Ausfallauswirkung**, um alle Knoten zu finden, die gestört würden, wenn der ausgewählte Knoten ausfällt oder entfernt wird. Dies ist nützlich für Änderungsauswirkungs-Analysen und Risikobewertungen.

### Erweiterte Ausfallauswirkung — „Welche Anforderungen sind betroffen?"

Die **erweiterte Ausfallauswirkung** ergänzt die Standard-Ausfallauswirkungsanalyse, indem sie jeden betroffenen Knoten mit seinen Anforderungsabdeckungsdaten korreliert. Für jedes betroffene Element können Sie sehen:

- **Welche Anforderungen** dieses Element abdecken (nach Anforderungs-ID)
- **Wie viele Anforderungen** betroffen sind
- Einen aggregierten **Risiko-Score**, der die Anzahl der betroffenen Anforderungen mit der Relevanz jedes Elements kombiniert

Geben Sie einen Knotencode ein und wählen Sie **📈 Erweiterte Auswirkung** in der Graph-Werkzeugleiste, um dieses Ergebnis anzuzeigen. Dieselbe Operation ist über die REST-API unter `GET /api/graph/node/{code}/enriched-failure-impact?maxHops=3` verfügbar. Siehe die [API-Referenz](API_REFERENCE.md#ausfallwirkungsanalyse) für vollständige Details.

> **Tipp:** Verwenden Sie die erweiterte Ausfallauswirkung zusammen mit dem Anforderungsabdeckungs-Panel (§11c), um zu priorisieren, welche Ausfälle das höchste Geschäftsrisiko tragen.

### Die Ergebnistabelle verstehen

Die Ergebnisse werden mit einem **Graph/Tabellen-Umschalter** dargestellt:

- **🔗 Graph-Ansicht** (Standard) — ein interaktives kräftebasiertes Knoten-Verbindungs-Diagramm, erstellt mit D3.js. Knoten sind nach Taxonomiekategorie eingefärbt, und der Ausgangsknoten ist mit einem dicken Rahmen hervorgehoben. Sie können Knoten ziehen, um das Layout neu anzuordnen, und mit der Maus darüberfahren, um Details zu sehen. Ein Klick auf einen Graphknoten füllt **Knoten-Code**; wählen Sie anschließend die gewünschte Abfrage in der Werkzeugleiste.
- **📊 Tabellenansicht** — listet die zurückgegebenen Elemente und Beziehungen auf. Ein Knotencode-Link füllt **Knoten-Code** für die nächste Abfrage über die Werkzeugleiste.

Die Tabelle/der Graph zeigt:

| Spalte | Bedeutung |
|---|---|
| Knotencode | Der eindeutige Bezeichner des verknüpften Knotens |
| Knotenname | Menschenlesbare Bezeichnung |
| Beziehungstyp | Der Typ der Beziehung (z. B. REALIZES, DEPENDS_ON) |
| Hops | Entfernung vom Ausgangsknoten |
| Relevanz | Auswirkungs-Score oder Ähnlichkeitsindikator |

![Upstream-Abfrage für BP-1327 ohne verbundene Katalogelemente](../images/21-graph-explorer-upstream.png)

> **Ausfallauswirkung-Beispiel:** Diese Abfrage für `BP-1327` lieferte keine verbundenen Katalogelemente. Das leere Ergebnis gilt für den gewählten Abfrageumfang; es belegt nicht, dass die Architektur der aktuellen Analyse keine Abhängigkeiten hat.

![Ausfallauswirkungsabfrage für BP-1327 mit leerem Katalogergebnis](../images/22-graph-explorer-failure.png)

Angenommene Vorschläge gehören zur Relationsprojektion des ausgewählten Workspaces. Der Graph Explorer fragt den primären Katalog ab; das Annehmen eines Workspace-Vorschlags fügt dieser Katalogabfrage nicht automatisch eine Kante hinzu. Prüfen Sie die Entscheidung in der Relationsansicht des ausgewählten Workspaces (siehe [Abschnitt 9](#9-working-with-relation-proposals)).

---

<a id="9-working-with-relation-proposals"></a>
<a id="guide-section-9"></a>
## 9. Arbeiten mit Beziehungsvorschlägen

Das System kann automatisch neue Beziehungen zwischen Taxonomieknoten mithilfe von KI vorschlagen. Diese Vorschläge werden in einer Überprüfungswarteschlange gespeichert, in der Sie sie akzeptieren oder ablehnen können.

<a id="vorschläge-auslösen--schaltfläche-an-einem-knoten"></a>
### Vorschläge auslösen

1. Finden Sie einen Taxonomieknoten im linken Panel, von dem Sie glauben, dass er mit anderen Knoten verknüpft sein sollte.
2. Öffnen Sie in der Knotenzeile das Aktionsmenü **⋯** und wählen Sie **Beziehungen vorschlagen**.
3. Das **Propose Relations Modal** öffnet sich.

![Modal „Relationen vorschlagen"](../images/13-propose-relations-modal.png)

### Auswahl eines Relationstyps

Im Modal „Relationen vorschlagen":

1. Bestätigen oder notieren Sie den oben angezeigten **Node Code**.
2. Verwenden Sie das Dropdown-Menü **Relation Type**, um den Typ der Relation auszuwählen, den die KI vorschlagen soll (z. B. REALIZES, SUPPORTS, DEPENDS_ON).
3. Klicken Sie auf **Generate Proposals**.
4. Das System sucht nach Kandidaten-Knoten und erstellt PENDING-Vorschläge. Nach dem Erzeugen der Vorschläge schließt sich der Dialog.

<a id="überprüfung-von-vorschlägen-filter-pending--all--accepted--rejected"></a>
### Gespeicherte Vorschläge prüfen

Öffnen Sie unter **Beziehungsvorschläge** den Bereich **Gespeicherte Vorschläge**. Mit den Filtern zeigen Sie die Einträge nach Status an:

- **Ausstehend** — Vorschläge, die auf Ihre Entscheidung warten.
- **Alle** — alle Vorschläge unabhängig vom Status.
- **Akzeptiert** — genehmigte Vorschläge aus dem lokalen Arbeitsbereich oder dem gemeinsamen Repository.
- **Abgelehnt** — Vorschläge, die Sie abgelehnt haben.

Die Vorschlagstabelle zeigt:
- Quell-Knoten und Ziel-Knoten (mit Namen und Codes)
- Vorgeschlagener Relationstyp
- Konfidenz-Wert (0–100 %) — wie sicher die KI bei dem Vorschlag ist
- KI-generierte Begründung, die erklärt, warum diese Relation vorgeschlagen wurde

![Panel „Relationsvorschläge"](../images/12-relation-proposals-panel.png)

Mit **Alle** zeigen Sie gespeicherte Vorschläge in jedem Status an. Im abgebildeten Beispiel ist die Liste leer.

![Vorschlags-Überprüfungswarteschlange — alle Vorschläge](../images/28-proposal-review-queue.png)

Öffnen Sie die Arbeitsarchitektur des Zielbranches. Unter **Ausstehend** stehen angenommene Vorschläge aus dem gemeinsamen Repository in einem eigenen Abschnitt oberhalb des Editors. Unter **Alle** erscheinen diese Vorschläge zusammen mit den übrigen Entscheidungen. In der aktuellen Analyse finden Sie dieselbe Liste unter **Architektur → Beziehungen**. Die Vorschau zeigt die betroffene Beziehung und den geprüften Zielstand. Der Link zur Annahme öffnet den belegten Git-Stand des Standardbranches in einem neuen Tab und wählt das Quellelement aus. Wurde der Vorschlag auf `main` angenommen und fehlt die Relation auf `entwurf`, übernimmt **Auf entwurf übernehmen** diese einzelne Relation. Die Vorschau zeigt auch, ob das Ziel die Entscheidung schon enthält oder eine abweichende Relation vorliegt. Die gemeinsame Inbox zählt die ursprüngliche Annahme einmal.

### Annehmen oder Ablehnen eines Vorschlags

Für jede Zeile in der Vorschlagstabelle:

- Klicken Sie auf **Accept**, um die Relation im ausgewählten Workspace zu genehmigen. Die Entscheidung wird in diesem Workspace-Kontext gespeichert und der Vorschlagsstatus ändert sich auf ACCEPTED.
- Klicken Sie auf **Reject**, um die Relation abzulehnen. Der Vorschlagsstatus ändert sich auf REJECTED.

Die grüne Statusanzeige **Akzeptiert** dokumentiert die Entscheidung für den abgebildeten lokalen Arbeitsbereich. Bei einem akzeptierten Vorschlag aus dem gemeinsamen Repository können Sie mit **Übernahme prüfen** den ausgewählten Zielbranch prüfen. Katalog-Graphabfragen haben einen eigenen Geltungsbereich und enthalten diese Workspace-Entscheidung nicht automatisch.

![Akzeptierter Vorschlag](../images/36-proposal-accepted.png)

Nach jeder Annahme- oder Ablehnungsaktion erscheint eine **Rückgängig-Toast-Benachrichtigung** in der unteren rechten Ecke für 8 Sekunden. Klicken Sie auf **↩️ Undo**, um den Vorschlag auf den Status PENDING zurückzusetzen (und, falls er akzeptiert wurde, die erstellte Relation zu löschen). Beim Rückgängigmachen prüft die Anwendung Vorschlags-ID, Herkunft und Entscheidung am ausgewählten Git-Stand. Enthält eine andere Bearbeitung oder ein anderer Branch eine abweichende Entscheidung für dieselbe Relation, öffnen Sie die Prüfung erneut in dem Branch, in dem sie gespeichert wurde.

### Massenaktionen

Beim Anzeigen ausstehender Vorschläge erscheint links eine **Checkbox-Spalte** und oberhalb der Tabelle eine **Massenaktionsleiste**:

1. Verwenden Sie die **Select All**-Checkbox in der Kopfzeile, um alle Vorschläge auszuwählen oder abzuwählen, oder wählen Sie einzelne Zeilen aus.
2. Klicken Sie auf **✅ Accept Selected**, um alle ausgewählten Vorschläge auf einmal anzunehmen.
3. Klicken Sie auf **❌ Reject Selected**, um alle ausgewählten Vorschläge auf einmal abzulehnen.
4. Die Rückgängig-Toast-Benachrichtigung nach einer Massenaktion ermöglicht es Ihnen, alle betroffenen Vorschläge mit einem Klick rückgängig zu machen.

### Konfidenz-Werte und Begründung verstehen

Die Spalte **Confidence** zeigt, wie stark die KI davon überzeugt ist, dass die vorgeschlagene Relation korrekt ist. Ein höherer Wert bedeutet einen sichereren Vorschlag. Die Spalte **Rationale** zeigt die Begründung der KI im Klartext. Verwenden Sie beides zusammen, um zu entscheiden, ob Sie annehmen oder ablehnen möchten.

---

<a id="10-exporting-results"></a>
<a id="guide-section-10"></a>
## 10. Ergebnisse exportieren

Öffnen Sie **Architektur → Export** für Diagramme, Baumdarstellungen, Daten und Berichte. Bewertungsabhängige Formate werden mit vorhandenen Analysebewertungen verfügbar; installierte Fähigkeiten und das ausgewählte Ergebnis bestimmen die angebotenen Formate.

![Exportgruppen mit im aufgenommenen Zustand gesperrten bewertungsabhängigen Aktionen](../images/23-export-buttons.png)

Die Aufnahme zeigt die installierten Gruppen und ihre Unterstützungskennzeichnung. Bewertungsabhängige Aktionen sind gesperrt, weil diese Ansicht keine geladenen Analysebewertungen enthält. Unter **Architektur → Export** stehen die Fähigkeiten Ihrer Installation.

Der Export-Tab bietet ein dediziertes Panel mit allen verfügbaren Exportformaten, gegliedert nach Kategorie (Diagramme, Daten, Berichte) sowie Importoptionen:

![Export-Tab — Gesamtansicht](../images/33-export-tab.png)

Der Export aus **Aktuelle Analyse** verwendet die geladene Arbeitsansicht. Für eine neue Analyse aktivieren Sie **Architekturansicht**. Für einen gespeicherten Stand wählen Sie in der Projekt-Workbench den gewünschten Snapshot. Der gemeinsame Berichtsdialog ist unten unter [Entscheidungsbericht konfigurieren](#configurable-decision-report) beschrieben.

Der [Referenzablauf](https://github.com/carstenartur/Taxonomy/blob/main/docs/testing/scenario-acceptance.md) erklärt die Copilot- und Workbench-Bedienelemente an einer nachvollziehbaren Hochwasseranforderung und beschreibt die zugehörige Export-QA.

> **Unterstützungsgrenze:** Browser-/SVG-/Vektor-PDF-Ansichten sind menschenlesbare Ansichten des ausgewählten Ergebnisses. Mermaid und JSON sind zweckgebundene Projektionen. ArchiMate-3.1- und Visio-2012-Downloads sind experimentelle begrenzte Teilmengen; Interoperabilität mit benannten Drittwerkzeugen sowie Öffnen/Bearbeiten/Speichern/erneutes Öffnen in Microsoft Visio Desktop sind nicht zertifiziert. Diese Bedienelemente belegen allein keine Gleichheit mit einem persistierten Snapshot; dafür ist ein ausdrücklich Snapshot-gebundener Architektur-Workbench-Endpunkt zu verwenden. Siehe die [Unterstützungsgrenze der Architekturexporte](FEATURE_MATRIX.md#unterstützungsgrenze-der-architekturexporte) sowie [#965](https://github.com/carstenartur/Taxonomy/issues/965), [#966](https://github.com/carstenartur/Taxonomy/issues/966) und [#967](https://github.com/carstenartur/Taxonomy/issues/967).

Für eine Übergabe an Sparx EA erzeugt der XMI-Direktexport eine neue Kopie. Wenn ein vorhandenes Modell seine GUID-Zuordnungen behalten soll, verwenden Sie eine geprüfte Verbindung im Architektureditor. Mit installiertem Sparx-Plugin ist dort auch eine native QEA-Aktualisierungskopie verfügbar. [Sparx-Export der Arbeitsansicht](SPARX_CURRENT_VIEW_EXPORT.md) · [Sparx-Werkzeugintegrationen](../features/sparx-integration-de.md)

### SVG-Export

Klicken Sie im Hauptbereich **Export** auf **📥 SVG**, um das vollständige ausgewählte Diagrammmodell als skalierbare Vektorgrafik herunterzuladen, einschließlich geschlossener und außerhalb des Bildausschnitts liegender Zweige. Die Aufnahme eines Bildausschnitts ist eine eigene Aktion. SVG eignet sich zum Einbetten in Dokumente und zum Bearbeiten in Vektorgrafiksoftware.

### PNG-Export

Klicken Sie im Hauptbereich **Export** auf **📥 PNG**, um dasselbe vollständige ausgewählte Modell wie bei SVG zu rasterisieren. Die Auflösungsauswahl bestimmt den Pixelmaßstab. Prüfen Sie Abmessungen und Lesbarkeit, insbesondere bei großen Diagrammen; die Aufnahme eines Bildausschnitts ist eine eigene Aktion.

### PDF (Drucken)

Klicken Sie im Hauptbereich **Export** auf **📥 PDF**, um ein Vektor-PDF des vollständigen ausgewählten Diagrammmodells herunterzuladen. **Diagramm drucken** und der Ganzseitendruck des Browsers sind eigene Aktionen mit eigenem Seitenlayout und Umfang.

### CSV (Bewertungen)

Klicken Sie auf **📥 CSV**, um aufgezeichnete Knoten-Codes, Namen und effektive Relevanz als kommagetrennte Datei herunterzuladen. `Score` ist die effektive Relevanz; die optionale Spalte `Reason` enthält eine Bewertungsdiagnose. Die vollständige gespeicherte Bewertungsbegründung und der Bewertungsverlauf stehen im gespeicherten Analyse-JSON.

Die Spalten `AnalysisTaxonomies` und `AnalysisMode` nennen den aufgezeichneten Analyseumfang. Bei älteren Ergebnissen ohne diese Information bleiben sie leer. Die Auswahl im Entscheidungsbericht-Dialog bezieht sich auf dessen Word-/HTML-/JSON-Bericht; CSV wird weiterhin über seine eigene Aktion erzeugt.

### Experimentelle Visio-2012-VSDX-Teilmenge

Klicken Sie auf **📥 Visio 2012 subset**, um die experimentelle begrenzte Visio-2012-VSDX-Teilmenge der Architekturansicht herunterzuladen. Das Paket enthält Ankerknoten, verwandte Elemente und beschriftete Beziehungen. Die technische Paketprüfung ist dokumentiert. Für Öffnen, Bearbeiten, Speichern und erneutes Öffnen in Microsoft Visio Desktop steht die Produktabnahme aus. [Externe Abnahme EXT-04](../internal/TODO-EXTERNAL-INPUT.md#ext-04)

Für ein exakt gespeichertes Ergebnis öffnen Sie die **Architecture Workbench**, wählen den Snapshot und prüfen die angezeigte Snapshot-/Commit-Identität sowie das Profil `visio-2012-opc-supported-subset-v3`. **Download Visio + manifest** liefert ein ZIP mit `diagram.vsdx`, `mapping-profile.json` und `manifest.json`. Die VSDX-Datei enthält dieselben Übergabe- und Profildaten zusätzlich eingebettet. Stabile Taxonomy-Identitäten, Originaltypen, Bewertungen, Auswahlmerkmale und freigegebene menschliche Review-Daten bleiben als typisierte Shape-Daten erhalten. Das Manifest beschreibt Abbildungen und Auslassungen und bindet VSDX und Profil mit SHA-256.

Die erste Seite enthält den vollständigen ausgewählten Graphen; eine zweite Seite zeigt eine nichtleere echte Teilmenge der Anker-/Impact-Auswahl. Die Datei enthält wiederverwendbare native Formen für Blöcke, Prozesse, Rollen, Anwendungen, Informationen, Dienste, Container und Verbindungen. Verbindungen sind an ausdrücklichen Randpunkten ihrer Formen angeheftet; die gewählte Seite wechselt nicht automatisch. Aufgezeichnete Container-Zugehörigkeiten werden nativ hinterlegt und bleiben außerhalb des semantischen Graphen. Das erzeugte Layout kann von der Browseransicht abweichen. Alle Grenzen gelten gemeinsam: 10.000 Eingabeelemente, 30.000 Beziehungen, 32 Diagrammseiten plus 128 Nachweis-/Anforderungsseiten, 20.000 dargestellte Knotenvorkommen einschließlich Textblöcken, 60.000 Konnektoren und 32 MiB unkomprimierte Paketdaten; einzelne Texte sind auf 32.767 Zeichen begrenzt. Nicht unterstützte Selbstbeziehungen oder fehlende Endpunkte führen zum Exportfehler ohne Teildownload.

Auf den Diagrammseiten stehen die Anforderung, der Bearbeiter und das Erstellungsdatum ihrer gespeicherten Version, die Snapshot-Zeit sowie Ersteller, Zeitpunkt und Softwareversion des Exports. Längere Originaltexte stehen vollständig auf zusätzlichen **Requirement**-Seiten; der Diagrammausschnitt ist als solcher gekennzeichnet. Die gespeicherte historische Version bleibt maßgeblich, auch wenn die Anforderung inzwischen geändert wurde. Die tatsächliche Exportzeit `exportedAt` ist von der Snapshot-Zeit getrennt. Exporte desselben Inhalts können deshalb unterschiedliche Zeitstempel und Prüfsummen haben. In ungespeicherten Arbeitsansichten wird der zur Analyse gehörende Eingabetext als Arbeitsstand gekennzeichnet; fehlende historische Angaben werden nicht erfunden.

Wenn die öffentliche Taxonomy-Adresse durch `TAXONOMY_EXPORT_PUBLIC_BASE_URL` konfiguriert ist, enthält ein gespeicherter Export einen anklickbaren Link zur Bearbeitungsseite genau dieser Anforderung. Der Link enthält keine Zugangsdaten und verlangt weiterhin die normale Anmeldung und Berechtigung. Wählen Sie gegebenenfalls den im Diagramm angegebenen Arbeitsbereich und Branch. Ohne konfigurierte Adresse oder bei einem ungespeicherten Arbeitsstand erläutert die Datei, warum kein Link verfügbar ist. Der Link öffnet den aktuellen Bearbeitungsstand; die im Export angegebene Versionsnummer identifiziert dessen ursprünglichen Text.

Dichte Diagramme erhalten native Beziehungsdetailseiten mit höchstens sechs Endpunkten und sechs Beziehungen pro Seite. Kompakte `R…`-Beziehungs- und `N…`-Knotenschlüssel verweisen über Shape-Daten auf die kanonischen IDs; jede Detailbeschriftung nennt Quelle → Ziel und den Typ, soweit dieser in das begrenzte Textfeld passt. Beschriftungen stehen aufrecht, und deckende Knoten verdecken kreuzende Linien. Lange Anzeigenamen werden umbrochen oder mit Auslassungszeichen gekürzt; der vollständige gespeicherte Name bleibt in `taxonomy.label`, Kürzungen werden ausgewiesen. Bei ausgeschöpftem Seiten-, Knoten-, Konnektor- oder Paketbytebudget nennt das Manifest Detailanzahl und abgedeckten Schlüsselbereich. Die vollständige Übersicht bleibt erhalten; weitere Beziehungen sind über native Shape-Daten oder das Berichtsinventar zugänglich. Detailseiten und Konnektoren bleiben editierbar.

Vollständige gespeicherte Knoten- und Beziehungsbegründungen stehen zusätzlich auf sichtbaren Nachweisseiten. Die `N…`-/`R…`-Schlüssel verbinden die kompakten Diagramme mit diesen umgebrochenen Originaltexten. Erforderliche Begründungen werden bei einem überschrittenen Exportlimit nicht stillschweigend weggelassen.

Die VSDX-Datei dient der visuellen Weiterbearbeitung. Änderungen verbleiben in dieser Datei. Für die Modellübergabe mit Typzuordnungen und Verlustbericht steht ArchiMate Exchange zur Verfügung. [VSDX-Profil und Abnahmeverfahren](../dev/VISIO_HANDOFF_PROFILE.md)

Wenn der Visio-Download fehlschlägt, halten Sie Build-Commit, genaue Fehlermeldung und gegebenenfalls die heruntergeladene Datei fest. Die Anwendung erkennt unter anderem Anmeldeseiten und unvollständige ZIP-Antworten vor dem Download.

### Experimentelle ArchiMate-3.1-Teilmenge

Klicken Sie auf **📥 ArchiMate 3.1 subset**, um die experimentelle begrenzte ArchiMate-3.1-Teilmenge herunterzuladen. Jede Datei wird gegen den festgeschriebenen 3.1-XSD-Satz validiert. Im Snapshot-Workbench enthält **Download ArchiMate + manifest** die XML-Datei, das versionierte Mapping-Profil und den maschinenlesbaren Verlustbericht. Stabile IDs, typisierte Eigenschaften und Ansichten bleiben im unterstützten Taxonomy-Roundtrip erhalten. Neue Workbench-Exporte verwenden Profil v4. Interoperabilität mit unabhängigen Werkzeugen ist für die getesteten Beispieldateien dokumentiert. Bei Rückgaben aus Archi meldet die Vorschau beobachtete Darstellungsänderungen anhand von Original und Rückexport. Eine allgemeine Produktzertifizierung steht aus. [Profil und Grenzen](../dev/ARCHIMATE_EXCHANGE_PROFILE.md) · [Archi-Rückgabe](../features/standards-interoperability-de.md#begrenzte-archi-rückgabe-als-katalogbeziehungen)

### Mermaid-Flowchart-Export

Klicken Sie auf **📥 Mermaid**, um die Architekturansicht als Mermaid-Flowchart-Textdatei (`.mmd`) herunterzuladen. Das generierte Diagramm verwendet:

- **Subgraphs** für jede Taxonomie-Ebene (Capabilities, Processes, Services usw.)
- **Farbcodierte Klassendefinitionen**, die dem Farbschema der Ebene entsprechen
- **Beschriftete Kanten**, die Beziehungstypen anzeigen (REALIZES, SUPPORTS usw.)
- **Anker-Markierungen** (★) und Relevanz-Prozentsätze

Die Mermaid-Datei kann direkt in GitHub-READMEs, Confluence-Seiten und jedem Markdown-Renderer eingebettet werden, der die Mermaid-Syntax unterstützt. Fügen Sie den Inhalt einfach in einen ` ```mermaid `-Codeblock ein.

### JSON-Bewertungsexport

Klicken Sie auf **📥 JSON** (in der Export-Gruppe, sichtbar nach einer erfolgreichen Analyse), um das aktuelle Analyseergebnis als `SavedAnalysis`-JSON-Datei herunterzuladen. Die Datei enthält:

- Den Text der Geschäftsanforderung
- Alle bewerteten Knoten-Codes und ihre Bewertungen (0–100)
- Die Begründungen/Erklärungen für jeden bewerteten Knoten
- Den Namen des LLM-Anbieters und einen Zeitstempel

Bei einer Kandidatenprüfung speichert das JSON-Dateiformat 5 auch die Größe der Kandidatenauswahl und den vorliegenden Prüfbericht mit Begründungen, Beiträgen, Zitaten und Beziehungen. Das funktioniert auch bei einer Prüfung ohne numerische Bewertungen.

Über **📤 Bewertungen laden** können Sie die Datei wieder öffnen oder das Ergebnis mit Kollegen teilen. Im Live-Bereich führt **Importierten Entscheidungsbaum öffnen** zu den Begründungen in der Datei. Beim Öffnen entsteht kein neuer Modellauftrag.

> **Semantische Unterscheidung:** Lesen Sie Zahlenwerte zusammen mit gespeichertem Bewertungsstatus, ausgewähltem Umfang und Abdeckung. Ein fehlender Wert ist kein negatives Ergebnis; eine Null aus einem älteren oder partiellen Import beweist allein keine erfolgreiche Bewertung. Erhalten Sie beim Laden mitgelieferten Status und Herkunft.

### Laden einer gespeicherten Analyse (Import)

Öffnen Sie **Architektur → Export → 📤 Bewertungen laden** (dort auch ohne vorhandene Bewertungen verfügbar), um eine zuvor exportierte `SavedAnalysis`-JSON-Datei zu laden. Nach Auswahl der Datei:

1. Der Text der Geschäftsanforderung wird im Textfeld wiederhergestellt.
2. Der Baum zeigt die gespeicherten Bewertungen. Bei einer Kandidatendatei stehen die qualitativen Prüfergebnisse wieder zur Verfügung.
3. Die Export-Schaltflächen werden sichtbar.
4. Eine Statusmeldung bestätigt, wie viele Knoten bewertet wurden, und meldet eventuelle Warnungen (z. B. Knoten-Codes, die in der aktuellen Taxonomie-Version nicht vorhanden sind).

Dies ermöglicht **Offline-Überprüfung** und **Reproduzierbarkeit** — Sie können ein bewertetes Ergebnis mit einem Kollegen teilen, der es ohne einen API-Schlüssel öffnen kann.

> 📖 Für den Import von Architekturmodellen aus externen Frameworks (UAF, APQC, C4/Structurizr) siehe **[Framework-Import](FRAMEWORK_IMPORT.md)**.

### Wann Export-Schaltflächen erscheinen

Der JSON-Export steht auch bei einer Kandidatenprüfung ohne Zahlenwerte zur Verfügung. Bewertungsabhängige Export-Schaltflächen werden mit einer gültigen gespeicherten Bewertung verfügbar; ein gespeicherter Nullwert zählt ebenfalls. Navigation oder Neuladen beweisen nicht, dass gespeicherte Arbeit verloren ist. Öffnen Sie im selben Kontext den gespeicherten Arbeitsentwurf oder Projektsnapshot und prüfen Sie den Status, bevor Sie Modellaufrufe wiederholen. Ein Hinweis **"📋 Analyze first to enable exports"** wird angezeigt, wenn Exporte nicht verfügbar sind. Führen Sie die Analyse erneut durch oder verwenden Sie **📤 Bewertungen laden**, um die Export-Schaltflächen wiederherzustellen.

---

<a id="10a-generating-reports-mdhtmldocx"></a>
### 10a. Berichte erstellen (MD/HTML/DOCX)

Der Export-Tab enthält einen Abschnitt **📄 Full Report** mit drei Schaltflächen, die einen umfassenden Architekturanalyse-Bericht in verschiedenen Formaten erstellen:

![Export-Tab mit Report-Buttons](../images/23-export-buttons.png)

| Schaltfläche | Format | Ausgabe |
|---|---|---|
| **📄 Report (.md)** | Markdown | Eine `.md`-Datei, anzeigbar in jedem Markdown-Editor oder Repository (GitHub, GitLab) |
| **📄 Report (.html)** | HTML | Eine eigenständige `.html`-Datei, die in jedem Browser geöffnet werden kann |
| **📄 Report (.docx)** | Word | Eine `.docx`-Datei für Microsoft Word oder LibreOffice Writer |

#### Einen Bericht erstellen

1. Führen Sie eine Analyse auf dem **Analyze**-Tab durch (Bewertungen müssen vorhanden sein).
2. Wechseln Sie zum **Export**-Tab.
3. Scrollen Sie zu **📄 Full Report** und klicken Sie auf die gewünschte Format-Schaltfläche.
4. Der Bericht wird serverseitig generiert und automatisch heruntergeladen.

#### Inhalt des Berichts

Jeder Bericht enthält:

- Den originalen **Geschäftsanforderungs**-Text.
- Einen bewerteten Taxonomie-Baum mit allen Knoten mit einer Bewertung ≥ 20.
- **Architekturempfehlungen** basierend auf der Analyse.
- Zusammenfassende Statistiken (Gesamtzahl bewerteter Knoten, Top-Kategorien).

> **Hinweis:** Die Bericht-Schaltflächen erscheinen nur, wenn Analysebewertungen vorhanden sind — dieselbe Bedingung wie bei den anderen Export-Schaltflächen (siehe [Wann Export-Schaltflächen erscheinen](#wann-export-schaltflächen-erscheinen)).

<a id="configurable-decision-report"></a>
### 10b. Entscheidungsbericht konfigurieren (Word/HTML/JSON/Visio)

Öffnen Sie **Entscheidungsbericht …** im Exportbereich unter **Decision Evidence**, auf der Detailseite einer gespeicherten Anforderung oder in deren Architekturansicht. Alle drei Einstiege verwenden denselben Dialog. Aus einer einzelnen Baumansicht wird die aktuelle Teil-Taxonomie vorausgewählt. Bei einem gespeicherten Ergebnis beziehen sich Auswahl und Bericht auf den ausgewählten Analysesnapshot.

Die Voreinstellung **Entscheidungsvorlage** für Word und HTML enthält die Ausgangsanforderung, belegte und bedingte Beiträge, offene Fragen und den Quellstand. Große Ergebnislisten zeigen bis zu fünf Einträge je Abschnitt und die Zahl der weiteren Einträge. **Vollständig** öffnet den detaillierten Bericht mit Baum, Einzelnachweisen und Bewertungsbegründungen. Bei direkten Snapshot-Downloads lässt sich diese Fassung mit `profile=FULL` auswählen.

#### Eine Visio-Zeichnung erkunden oder als Wandplan drucken

Wählen Sie **Visio (.vsdx)**, um einzelne Shapes und Verbinder zu bearbeiten. Markieren Sie in Visio einen Knoten und öffnen Sie die **Shape-Daten**. Dort stehen seine gespeicherte Bewertung und Begründung, soweit vorhanden. **Visio PDF (.pdf)** liefert feste Zeichnungsseiten zum Lesen, Weitergeben oder Drucken. Das PDF-Format erscheint, wenn die PDF-Erzeugung aktiviert ist.

| Zeichnungslayout | Verwendung |
|---|---|
| **Am Bildschirm erkunden** (Voreinstellung) | Vergrößern Sie die Entscheidungsbäume der gewählten Taxonomien und verfolgen Sie einzelne Pfade. Eine vorhandene gespeicherte Architektur erhält eine eigene Zeichnung. In der VSDX-Datei können Sie Shapes verschieben und bearbeiten. |
| **Als Wandplan drucken** | Wählen Sie A4, A3, A2, A1 oder A0 im Querformat. Voreingestellt ist **A1** (841 × 594 mm). Mit **Kurzbegründungen auf der Zeichnung anzeigen** drucken Sie kurze Fassungen der gespeicherten Begründungen direkt an den Knoten. |

**Zuständigkeiten anzeigen** ist in beiden Varianten voreingestellt. Vorhandene organisatorische Zuordnungen erscheinen an den zugehörigen Knoten. Deaktivieren Sie die Option, wenn Sie die Zuordnungen ausblenden möchten. **Berichtsanhang hinzufügen** ist anfangs ausgeschaltet. Aktivieren Sie die Option für ergänzende Seiten, darunter den vollständigen Anforderungstext, sofern er vorliegt.

Prüfen Sie für den Wandplan die Papiermaße und die ausgewählten Taxonomiekürzel im Dialog. Zum Drucken auf A1 oder A0 wählen Sie das passende Medium auch im Druckertreiber des Großformatdruckers. Wenn **Druckvorschau erstellen** verfügbar ist, klicken Sie darauf und anschließend auf **Druckvorschau öffnen (neuer Tab)**. Sie sehen das PDF für Ihre Auswahl. Eine Änderung etwa am Papierformat oder an den Taxonomien hebt die Vorschau auf. Erstellen Sie sie vor dem Drucken erneut. Ist die PDF-Vorschau hier nicht verfügbar, laden Sie die VSDX-Datei herunter und öffnen Sie die Druckvorschau in Visio.

#### Einen Word-Bericht mit Übersicht und Begründungen erstellen

1. Öffnen Sie das gewünschte Analyseergebnis und anschließend **Entscheidungsbericht …**.
2. Behalten Sie **Word (.docx)** und den voreingestellten Umfang **Standard** bei. Für eine kürzere Übersicht können Sie **Kompakt** wählen. Prüfen Sie außerdem **Dokumentsprache**; **Wie Analyse** übernimmt die aufgezeichnete Analysesprache.
3. Markieren Sie unter **Taxonomien im Bericht** die benötigte Teil-Taxonomie, beispielsweise **CP**. Für eine kleine Auswahl können Sie mehrere Taxonomien markieren. Mindestens eine muss ausgewählt bleiben.
4. Prüfen Sie die Quellenangabe und den **aufgezeichneten Analyseumfang**. Taxonomien außerhalb dieses Umfangs sind nicht auswählbar.
5. Öffnen Sie bei Bedarf **Weitere Optionen**. Wählen Sie **Kurz – Hauptabschnitte** oder **Keines** für das Inhaltsverzeichnis und **Automatisch (Querformat)** für den Entscheidungsbaum.
6. Klicken Sie auf **Herunterladen**. Der Export verwendet vorhandene Bewertungen und Begründungen; er startet keine neue Analyse.

Die folgenden Abbildungen zeigen die aktuelle Dialogkomponente mit gekennzeichneten Beispieldaten.

![Entscheidungsbericht: Word, Standardumfang und ausgewählte Teil-Taxonomie CP; IP liegt außerhalb des Analyseumfangs](../images/decision-export-dialog-de.png)

#### Umfang und weitere Optionen

| Umfang | Voreingestellte Inhalte |
|---|---|
| **Kompakt** | Kurze Zusammenfassung mit wesentlichen gespeicherten Begründungen je ausgewählter Taxonomie und vollständiger gespeicherter Entscheidungsbaum; ohne Deckblatt; vollständige Originalbegründungen bleiben über die Knotenschlüssel zugänglich |
| **Standard** | Zusätzlich Entscheidungsbegründungen und verfügbare gespeicherte Architektur |
| **Vollständig** | Zusätzlich Deckblatt und ausführliche Nachweise |

Der Dialog beginnt mit **Standard**, kurzem Inhaltsverzeichnis und **Automatisch (Querformat)**. Eine Änderung des Inhaltsumfangs erhält das gewählte Baumlayout und Inhaltsverzeichnis. Auch ein vollständiger Bericht bleibt dadurch grafisch; **Tabelle** ist weiterhin ausdrücklich auswählbar.

Unter **Weitere Optionen** können Sie die Abschnitte einzeln wählen. Das Inhaltsverzeichnis lässt sich auf Hauptabschnitte verkürzen, ausführlich ausgeben oder weglassen. Bei einer reinen Taxonomieanalyse ist der Abschnitt für gespeicherte Architektur deaktiviert. Verfügbare Quellangaben, Status und Warnungen bleiben auch in einem kurzen Bericht sichtbar.

Der Word-Bericht beginnt mit einer Übersicht je ausgewählter Teiltaxonomie: Bereichsrelevanz, Bewertungsstand, wesentlicher Entscheidungspfad und gespeicherte Begründung. Auch Bereiche ohne positive Treffer oder ohne abgeschlossene Bewertung erscheinen dort. Anschließend zeigen verbundene Baumgrafiken die Eltern-Kind-Beziehungen, Zahlenwerte und Relevanzbalken. Für die gedruckten Seiten werden die Knoten je Teiltaxonomie vertikal und eingerückt angeordnet; das räumliche Layout unterscheidet sich von der gemeinsamen Browseransicht. Ein anklickbarer Knotenschlüssel unter jeder Grafik führt zur vollständigen Begründung; von dort gelangen Sie zum zugehörigen Baum zurück. Entscheidungskapitel und Begründungen stehen vor umfangreichen Architektur- und Herkunftsnachweisen.

Der Export verwendet die bereits gespeicherten Begründungen. Für ausführlichere Begründungen wählen Sie vor einer neuen Analyse **Werkzeuge → Servereinstellungen → LLM-Konfiguration → Begründungsumfang → Ausführlich**. Die Auswahl des Berichtsumfangs **Kompakt**, **Standard** oder **Vollständig** steuert die enthaltenen Abschnitte; sie erzeugt keine zusätzlichen Modellantworten.

![Weitere Exportoptionen: kurzes Inhaltsverzeichnis, A4-Querformat und einzeln wählbare Berichtsabschnitte](../images/decision-export-options-de.png)

**Automatisch (Querformat)** setzt einen kleinen Baum auf eine A4-Querformatseite, verwendet bei Bedarf A3 und verteilt größere Bäume vollständig auf lesbare Folgeseiten. **A4 quer – eine Seite** und **A3 quer – eine Seite** gelten jeweils pro ausgewählter Taxonomie. Wenn der vollständige Baum dort nicht lesbar hineinpasst, wird ein Hinweis angezeigt. Wählen Sie dann **Automatisch**, **A3** oder **Tabelle**. Bei mehreren Taxonomien erhält jeder Baum seinen eigenen Seitenbereich. Die kurze Einleitung kann zusätzlich eine Hochformatseite beanspruchen.

Die Baumdarstellung berücksichtigt die gespeicherten Entscheidungen einschließlich verworfener und offener Alternativen. Ein zugeklappter Zweig im Browser kürzt den Bericht nicht. Ein gewählter Ausschnitt macht eine unvollständige Gesamtanalyse nicht vollständig; deren Status und Warnungen bleiben erhalten.

#### Andere Formate, kleine Bildschirme und erneuter Versuch

**HTML** übernimmt die Inhaltsauswahl und zeigt den Baum als Vektorgrafik oder Tabelle. Das Drucklayout hängt vom Browser ab. **JSON** enthält die vollständigen strukturierten Nachweise der gewählten Taxonomien; Inhaltsumfang und Seitenlayout werden dafür ausgeblendet. Der JSON-Entscheidungsbericht ist ein eigener Export neben der vorhandenen Aktion zum Speichern von Analysebewertungen.

Auf einem schmalen Bildschirm bleibt derselbe Dialog verfügbar. Die häufig benötigten Angaben stehen zuerst; zusätzliche Einstellungen öffnen Sie über **Weitere Optionen**.

![Exportdialog auf einem schmalen Bildschirm mit Format, Umfang, Taxonomieauswahl und Download-Aktion](../images/decision-export-mobile-de.png)

Schlägt ein Download fehl, bleiben Ihre Einstellungen im geöffneten Dialog erhalten. Lesen Sie den Hinweis, passen Sie gegebenenfalls das Seitenformat an und wählen Sie erneut **Herunterladen**. Wenn der gespeicherte Umfang nicht geladen werden konnte, verwenden Sie **Erneut laden**. **Abbrechen** oder die Escape-Taste schließen den Dialog, solange kein Download läuft.

### Originalquelle eines Architekturelements nachschlagen

Wählen Sie in der Architekturansicht ein Element. Für Katalogzeilen mit Quellenangabe erscheinen die ursprünglichen Werte aus **Source** und **Reference**. Der Katalogstand bezeichnet die für die Analyse gespeicherte Taxonomie. Bei einem älteren Ergebnis kann die Anwendung die Angaben aus dem damals gespeicherten Katalogbaum wiederherstellen.

In Visio stehen die Angaben in den Shape-Daten, in Archi in den Elementeigenschaften. In Word und PDF finden Sie sie über die Elementkennung im Verzeichnis. Mermaid zeigt einen kurzen Beleg am Knoten und den vollständigen Eintrag im Diagrammquelltext. Über das Exportmenü der Analyse oder der gespeicherten Architektur können Sie die Elemente und gerichteten Beziehungen als Excel oder CSV herunterladen. Die Excel-Arbeitsmappe enthält für beide jeweils ein eigenes Blatt. [Geprüfte Originaldateien und visueller Vergleich](../testing/fragment-reuse/source-pilots/export-formats/README.md)

Weitere Einzelheiten zu Quellen, Formatgrenzen und Screenshot-Herkunft stehen in den [Exportverträgen und Prüfnachweisen](https://github.com/carstenartur/Taxonomy/blob/main/docs/testing/contextual-exports.md).

---

<a id="11-search"></a>
<a id="guide-section-11"></a>
## 11. Suche

Das Panel **Search Taxonomy** im Taxonomie-Katalog (einklappbar, über dem Baum) bietet vier Suchmodi zum Auffinden von Taxonomie-Knoten. Öffnen Sie es durch Klicken auf die Zusammenfassung **🔍 Search Taxonomy**.

### Suchmodi

| Modus | Beschreibung | Embeddings erforderlich? |
|---|---|---|
| **Full-text** | Lucene-basierte Schlüsselwortsuche über Knotennamen und -beschreibungen | Nein |
| **Semantic** | KNN-Vektorähnlichkeit unter Verwendung von Satz-Embeddings | Ja |
| **Hybrid** | Reciprocal Rank Fusion, die Volltext- und semantische Ergebnisse kombiniert | Ja |
| **Graph** | Graph-semantische Suche einschließlich relationsbewusster Ergebnisse | Ja |

### Verwendung des Suchpanels

Eingabebeispiel und sichtbare Hilfe passen sich dem gewählten Modus an. **Full-text** akzeptiert Stichwörter oder vollständige beziehungsweise angefangene Knoten-Codes, etwa `BP-1000`. **Semantic** akzeptiert natürliche Sprache, etwa „Wie erfassen wir Arbeitszeiten sicher?“; eine besondere Suchsyntax ist nicht erforderlich. **Hybrid** akzeptiert Stichwörter oder natürliche Sprache und kombiniert beide Trefferarten. **Graph** akzeptiert ein natürlichsprachliches Thema und benötigt einen unterstützten, bereiten ausgewählten Branch, wie unten beschrieben.

1. Wählen Sie einen **Suchmodus** aus dem Dropdown-Menü und lesen Sie seine Eingabehilfe.
2. Geben Sie Ihre Abfrage in das **Sucheingabefeld** ein.
3. Wählen Sie die **maximale Ergebnisanzahl** (10, 20 oder 50).
4. Klicken Sie auf **🔍 Search** oder drücken Sie die Eingabetaste.
5. Die Ergebnisse erscheinen als anklickbare Liste. Klicken Sie auf ein Ergebnis, um den Knoten im Taxonomie-Baum hervorzuheben.

Bei **Hybrid** öffnet **Architektur anzeigen** denselben Graphen wie die Live-Vorschau. Die Nummer auf der Karte ist der Rang in der Trefferliste. Direkte Treffer stammen aus dem Referenzkatalog. Der Graph ergänzt indirekte Treffer über eine erfasste Beziehung im ausgewählten Modell. Für einen unveröffentlichten Arbeitsstand verwendet die Suche genau diese Revision und den zugehörigen Katalog. Bei einem veröffentlichten Git-Stand prüft sie die Beziehungen gegen den gewählten Commit. **Mehr Beziehungen** prüft jeweils die nächsten fünf direkten Treffer. Kann die Anwendung den Stand nicht verifizieren, bleiben die direkten Treffer sichtbar. Über **Zur Trefferliste** kommen Sie zur ursprünglichen Suche zurück.

Wenn Sie ein Ergebnis per Maus oder Tastatur aktivieren, wird sein Knoten auch im **Graph Explorer** ausgewählt; der aktuelle Abfragemodus und die Hop-Grenze bleiben erhalten. **Vorheriges** und **Nächstes** verwenden dieselbe verknüpfte Auswahl. Auswahl, Fokusmodus, Filter und Ausschnitt des Architekturdiagramms bleiben erhalten. Ihr aktueller Arbeitsbereich, die Architekturquelle und Editorentwürfe bleiben erhalten.

Darstellungen der Suchmodi:

![Volltextsuche-Ergebnisse](../images/29-search-fulltext.png)

![Semantische Suche-Ergebnisse](../images/30-search-semantic.png)

![Hybridsuche-Ergebnisse](../images/31-search-hybrid.png)

Knotenabfragen im Graph Explorer und die graph-semantische Suche sind getrennte Operationen.

Der Graph-Modus prüft das ausgewählte Repository, die Arbeitskopie und den Branch. Für einen Branch mit projizierten Beziehungen verwendet die Suche die veröffentlichten Knoten- und Beziehungsvektoren für dessen aktuellen Commit und das verwendete Embedding-Modell. Sobald dieser Index bereit ist, können Sie den Graph-Modus auswählen, auch während der globale Index aufgebaut wird. Beim Branchwechsel bleibt der Suchtext erhalten, und die Treffer der vorherigen Quelle verschwinden.

### Embedding-Status

Das Badge **🧠 Embeddings** im aufgeklappten **Systemstatus** zeigt an, ob semantische Embeddings verfügbar sind:

- **🧠 Embeddings: N nodes** (blau) — Embeddings sind geladen; die Modusverfügbarkeit hängt zusätzlich vom Indexstatus ab, und Graph prüft bei jeder Anfrage den ausgewählten Geltungsbereich.
- **🧠 Embeddings: unavailable** (grau) — der globale semantische Index ist nicht verfügbar. Die Graph-Suche prüft die Bereitschaft des ausgewählten Branches separat.

Ist das Embedding-Modell selbst nicht verfügbar, sind die Optionen Semantic, Hybrid und Graph ausgegraut.

### Ähnliche Knoten finden

Jede Taxonomie-Knotenzeile enthält eine Schaltfläche **🔍 Similar**. Durch Klicken darauf wird das Suchpanel geöffnet und die 10 semantisch ähnlichsten Knoten aufgelistet (erfordert Embeddings).

---

<a id="11a-quality-dashboard"></a>
<a id="guide-section-12"></a>
## 11a. Qualitäts-Dashboard

Das Panel **📊 Quality Dashboard** (rechte Spalte, einklappbar) zeigt Metriken zur Qualität der Relationsvorschläge an. Öffnen Sie es durch Klicken auf die Zusammenfassung; die Metriken werden automatisch geladen.

Das Dashboard zählt die gespeicherten Vorschläge des ausgewählten Repositorys. In einem persönlichen Workspace sind auch zentrale Vorschläge desselben Repositorys sichtbar. Bewertungen anderer Workspaces und Repositorys sind ausgeschlossen. Branches desselben Workspaces teilen sich diesen Prüfverlauf. Gesamtwerte, Aufschlüsselung nach Beziehungstyp und abgelehnte Beispiele stammen aus einer gemeinsamen Abfrage. Eine Annahme oder Rücknahme wirkt auf den ausgewählten Git-Branch und erfordert dessen aktuellen Stand. Für einen früheren Git-Commit lässt sich der Prüfverlauf nicht abrufen.

### Zusammenfassende Metriken

| Metrik | Beschreibung |
|---|---|
| **Total** | Gesamtzahl der generierten Vorschläge |
| **Accepted** | Akzeptierte und in Relationen umgewandelte Vorschläge |
| **Rejected** | Von einem Prüfer abgelehnte Vorschläge |
| **Pending** | Vorschläge, die auf Überprüfung warten |
| **Rate** | Annahmequote (akzeptiert ÷ gesamt, als Prozentsatz) |

### Nach Relationstyp

Eine Aufschlüsselungstabelle zeigt, wie viele Vorschläge jedes Relationstyps vorgeschlagen, akzeptiert, abgelehnt wurden und wie hoch die Annahmequote für diesen Typ ist.

### Am häufigsten abgelehnt

Die Tabelle listet die Vorschläge mit der höchsten Konfidenz auf, die abgelehnt wurden (falsch-positive Ergebnisse mit höchster Konfidenz). Bewegen Sie den Mauszeiger über eine Zeile, um die Ablehnungsbegründung zu sehen.

Klicken Sie auf **🔄 Refresh**, um das Dashboard jederzeit neu zu laden.

---

<a id="guide-section-13"></a>
## 11b. Relations-Browser

Das Panel **🔗 Relations Browser** (rechte Spalte, einklappbar) ermöglicht es Ihnen, bestätigte Taxonomie-Relationen zu durchsuchen, zu erstellen und zu löschen.

### Relationen durchsuchen

1. Öffnen Sie das Panel **🔗 Relations Browser**.
2. Filtern Sie optional nach Relationstyp über das Dropdown-Menü.
3. Eine Tabelle listet alle passenden Relationen mit Quelle, Ziel, Typ und Herkunft auf.

Wenn die Relationsansicht noch nicht aufgebaut oder veraltet ist, zeigt das Panel Repository, Arbeitsbereich, Branch und Git-Revision an. Mit **Relationsansicht wiederherstellen** wird diese abgeleitete Ansicht aus dem aktuellen gespeicherten Stand neu aufgebaut. Dafür ist die bestehende Berechtigung zum Neuaufbau erforderlich. Sobald die Ansicht bereit ist, lädt die Tabelle automatisch neu.

### Eine Relation erstellen

1. Klicken Sie auf **➕ New Relation**, um das Modal „Relation erstellen" zu öffnen.
2. Geben Sie den **Source Node Code** und den **Target Node Code** ein.
3. Wählen Sie den **Relation Type**.
4. Fügen Sie optional eine **Description** hinzu.
5. Klicken Sie auf **Create**.

### Eine Relation löschen

Klicken Sie auf die Schaltfläche **✖** in einer Relationszeile und bestätigen Sie die Löschung.

### Anforderungs-Auswirkungsanalyse

Die Schaltfläche **🎯 Req. Impact** im Graph-Explorer-Panel führt eine transitive Auswirkungsanalyse basierend auf den aktuellen Analyse-Bewertungen durch. Sie zeigt, welche Taxonomie-Elemente indirekt über den Relationsgraphen betroffen sind.

1. Führen Sie zunächst eine Analyse durch (siehe [Abschnitt 4](#4-analyzing-a-business-requirement)).
2. Klicken Sie auf **🎯 Req. Impact** im Graph-Explorer.
3. Die Ergebnisse zeigen betroffene Elemente und die durchlaufenen Beziehungen.

Öffnen Sie für die Belege einer gespeicherten Anforderungsanalyse das Register
**Analysen** in der Anforderung und wählen Sie das gespeicherte Ergebnis.
**Belege zur Auswirkungsanalyse** führt zur damals analysierten
Anforderungsversion. Der Architekturlink öffnet den aufgezeichneten Git-Stand
oder bei einer Arbeitsrevision ohne belegten Git-Stand die genaue gespeicherte
Modellrevision.

---

<a id="11c-requirement-coverage"></a>
<a id="guide-section-14"></a>
## 11c. Anforderungsabdeckung

Das Panel **📋 Requirement Coverage** (rechte Spalte, einklappbar) verfolgt, welche Taxonomie-Knoten durch Ihre erfassten Anforderungen abgedeckt sind, und hebt Knoten hervor, die noch nicht durch eine Anforderung abgedeckt wurden (Lücken-Kandidaten).

### Öffnen des Panels

Klicken Sie auf die Zusammenfassung **📋 Requirement Coverage** in der rechten Spalte. Die Abdeckungsstatistiken werden automatisch aus der Datenbank geladen.

<img src="../images/26-coverage-dashboard-empty.png" alt="Abdeckungs-Dashboard — leerer Zustand" width="600">

### Zusammenfassende Metriken

| Metrik | Beschreibung |
|---|---|
| **Total nodes** | Gesamtzahl der Taxonomie-Knoten |
| **Covered** | Knoten, die durch mindestens eine Anforderung abgedeckt sind |
| **Uncovered** | Knoten ohne Anforderungsabdeckung (Lücken-Kandidaten) |
| **Coverage %** | Prozentsatz der Knoten, die eine Abdeckung haben |
| **Requirements** | Eindeutige Anforderungs-IDs, die erfasst wurden |
| **Avg req/node** | Durchschnittliche Anzahl von Anforderungen pro abgedecktem Knoten |

### Am häufigsten abgedeckte Knoten

Eine Tabelle, die die 10 Knoten zeigt, die durch die meisten Anforderungen abgedeckt werden. Klicken Sie auf einen Knoten-Code, um die Liste der Anforderungen anzuzeigen, die ihn abdecken, zusammen mit Bewertungen und Analyse-Zeitstempeln.

### Lücken-Kandidaten

Eine Tabelle, die bis zu 10 Knoten ohne Anforderungsabdeckung zeigt. Diese sind erstrangige Kandidaten für Architekturlücken — keine bestehende Anforderung adressiert diese Elemente.

<img src="../images/27-coverage-dashboard-data.png" alt="Abdeckungs-Dashboard — nach Aufzeichnung einer Analyse" width="600">

### Aufzeichnung einer Analyse

1. Führen Sie eine Anforderungsanalyse im Hauptpanel durch (geben Sie Ihren Geschäftstext ein und klicken Sie auf **Analyse**).
2. Öffnen Sie das Panel **📋 Requirement Coverage**.
3. Klicken Sie auf **📥 Record Current Analysis**.
4. Geben Sie bei Aufforderung eine kurze Anforderungskennung ein (z. B. `REQ-101`).
5. Die Analyse-Bewertungen werden an den Server gesendet; Knoten mit einer Bewertung ≥ 50 werden als durch diese Anforderung abgedeckt erfasst.

Klicken Sie auf **🔄 Refresh**, um die Abdeckungsstatistiken nach der Aufzeichnung neuer Analysen neu zu laden.

> **Tipp:** Verwenden Sie aussagekräftige Anforderungs-IDs (z. B. `REQ-001-COMMS`, `SPRINT-3-SEC`), um im Laufe der Zeit ein Anforderungsregister aufzubauen und die Architekturabdeckung pro Sprint oder Release zu verfolgen.

---

<a id="11d-architecture-gap-analysis"></a>
<a id="guide-section-15"></a>
## 11d. Architektur-Lückenanalyse

Die **Architektur-Lückenanalyse** identifiziert fehlende architektonische Relationen, indem verglichen wird, was *existieren sollte* (gemäß der Kompatibilitätsmatrix) mit dem, was *tatsächlich* in der Wissensbasis vorhanden ist.

### Was sie bewirkt

Für jeden hoch bewerteten Knoten aus einer Anforderungsanalyse prüft die Lückenanalyse:

1. **Erwartete ausgehende Relationen** — welche Relationstypen sollte die Taxonomie-Wurzel dieses Knotens haben? (z. B. sollte eine Capability eine Core Service `REALIZES`)
2. **Tatsächliche Relationen** — welche dieser erwarteten Relationen existieren tatsächlich in der Wissensbasis?
3. **Fehlende Relationen** — die Differenz: erwartet minus tatsächlich.

### Verwendung der API

Senden Sie eine `POST`-Anfrage an `/api/gap/analyze` mit den Bewertungen aus einer Anforderungsanalyse:

```json
{
  "scores":       { "CP": 85, "BP": 72 },
  "businessText": "Secure voice communications",
  "minScore":     50
}
```

Die Antwort enthält:

| Feld | Beschreibung |
|---|---|
| **Missing relations** | Erwartete, aber fehlende Relationen (z. B. „CP hat keine REALIZES-Relation zu einem CR-Knoten") |
| **Incomplete patterns** | Relationsketten mit mindestens einem fehlenden Schritt |
| **Coverage gaps** | Knoten mit hohen Bewertungen, denen erwartete architektonische Nachbarn fehlen |

### Interpretation der Ergebnisse

- **Missing relations** sagen Ihnen, *welche Verbindungen in der Wissensbasis erstellt werden müssen*, um die Architektur zu vervollständigen.
- **Incomplete patterns** zeigen, *welche Relationskette unterbrochen ist* und wo.
- **Coverage gaps** heben Knoten hervor, die für die Anforderung wichtig, aber architektonisch isoliert sind.

> **Tipp:** Verwenden Sie nach einer Lückenanalyse die Funktion „Relationsvorschläge" (§9), um neue Relationen vorzuschlagen, die die identifizierten Lücken füllen.

Siehe die [API-Referenz](API_REFERENCE.md#lückenanalyse) für die vollständige Anfrage-/Antwort-Dokumentation.

---

<a id="11e-architecture-recommendation"></a>
<a id="guide-section-16"></a>
## 11e. Architektur-Empfehlung

Die Funktion **Architektur-Empfehlung** kombiniert Anforderungsbewertung, Lückenanalyse und semantische Suche in einer automatisierten Pipeline, die Architekturempfehlungen für eine Geschäftsanforderung erstellt.

### Was sie bewirkt

Die Empfehlungs-Pipeline führt vier Schritte aus:

1. **Elemente bestätigen** — Die deterministische Empfehlungsansicht bezeichnet Knoten oberhalb ihrer eingestellten Schwelle (beispielsweise ≥ 70) als bestätigte Kandidaten. Dies ist keine menschliche Freigabe und beweist nicht, dass kleine Abhängigkeitsgewichte entbehrlich sind.
2. **Lückenanalyse** — identifiziert fehlende architektonische Verbindungen (siehe §11d).
3. **Kandidatenvorschlag** — für jede Lücke werden Kandidaten-Knoten aus der fehlenden Taxonomie-Wurzel vorgeschlagen, geordnet nach semantischer Ähnlichkeit zur Geschäftsanforderung, wenn das Embedding-Modell verfügbar ist.
4. **Relationsvorschlag** — schlägt Relationen vor, die die identifizierten Lücken füllen würden.

### Verwendung der API

Senden Sie eine `POST`-Anfrage an `/api/recommend`:

```json
{
  "scores":       { "CP": 85, "BP": 72 },
  "businessText": "Secure voice communications",
  "minScore":     50
}
```

Die Antwort enthält:

| Feld | Beschreibung |
|---|---|
| **Confirmed elements** | Hoch-konfidente übereinstimmende Knoten (Bewertung ≥ 70) |
| **Proposed elements** | KI-vorgeschlagene Knoten zum Füllen von Lücken |
| **Suggested relations** | Relationen, die die Architektur vervollständigen würden |
| **Confidence** | Gesamtvertrauens-Prozentsatz |
| **Reasoning** | Schritt-für-Schritt-Protokoll der Empfehlungs-Pipeline |

### Interpretation der Ergebnisse

- **Confidence** spiegelt wider, wie vollständig die bestehende Architektur für die gegebene Anforderung ist: `bestätigt / (bestätigt + Lücken) × 100%`.
- **Proposed elements** sind Vorschläge — sie sollten von einem Architekten überprüft werden, bevor sie akzeptiert werden.
- **Suggested relations** können manuell über den Relations-Browser (§11b) oder durch Annahme von Vorschlägen (§9) erstellt werden.

> **Tipp:** Verwenden Sie die Empfehlungs-Pipeline nach einer ersten Analyse, um einen umfassenden Überblick darüber zu erhalten, was vorhanden ist, was fehlt und was dagegen unternommen werden sollte.

Siehe die [API-Referenz](API_REFERENCE.md#empfehlungen) für die vollständige Anfrage-/Antwort-Dokumentation.

---

<a id="11f-architecture-pattern-detection"></a>
<a id="guide-section-17"></a>
## 11f. Erkennung von Architekturmustern

Die Funktion **Erkennung von Architekturmustern** prüft, ob Standard-Architekturmuster im Relationsgraphen vorhanden sind (vollständig oder teilweise vollständig).

### Vordefinierte Muster

Das System prüft die folgenden Architekturmuster:

| Muster | Kette | Beschreibung |
|---|---|---|
| **Full Stack** | CP → REALIZES → CR → SUPPORTS → BP → CONSUMES → IP | Eine Fähigkeit, die vollständig durch Services, Prozesse und Informationsprodukte realisiert wird |
| **App Chain** | UA → USES → CR → SUPPORTS → BP | Eine Benutzeranwendung, die Services nutzt, die Geschäftsprozesse unterstützen |
| **Role Chain** | BR → ASSIGNED_TO → BP → CONSUMES → IP | Eine Geschäftsrolle, die einem Prozess zugewiesen ist, der Informationsprodukte nutzt |

### Verwendung der API

**Für einen bestimmten Knoten:**

```
GET /api/patterns/detect?nodeCode=CP
```

**Für bewertete Knoten aus einer Analyse:**

```json
POST /api/patterns/detect
{
  "scores": { "CP": 85, "BP": 72 },
  "minScore": 50
}
```

### Interpretation der Ergebnisse

Die Antwort zeigt:

| Feld | Beschreibung |
|---|---|
| **Matched patterns** | Muster, die zu 100 % vollständig sind |
| **Incomplete patterns** | Muster, bei denen mindestens ein Schritt vorhanden ist, aber einige fehlen |
| **Pattern coverage** | Prozentsatz der erkannten Muster, die vollständig übereinstimmen |

Für jedes Muster können Sie sehen:
- **Expected steps** — alle Schritte, die das Muster erfordert
- **Present steps** — Schritte, die im Graphen vorhanden sind
- **Missing steps** — Schritte, die fehlen
- **Completeness** — Prozentsatz der vorhandenen Schritte (0–100 %)

> **Tipp:** Unvollständige Muster offenbaren spezifische architektonische Lücken. Verwenden Sie die fehlenden Schritte
> als Orientierung, welche Relationen als Nächstes erstellt werden sollten — entweder manuell oder über die Relationsvorschlags-Pipeline (§9).

Siehe die [API-Referenz](API_REFERENCE.md#mustererkennung) für die vollständige Anfrage-/Antwort-Dokumentation.

---

<a id="11g-architecture-dsl"></a>
<a id="guide-section-18"></a>
## 11g. Architektur-DSL

Die **Architektur-DSL** ist eine textbasierte domänenspezifische Sprache zur Beschreibung von Architekturmodellen als versionierbare, diff-freundliche Quelldateien. Sie dient als **Single Source of Truth** für Architekturdefinitionen — Änderungen werden in ein Git-gestütztes Repository committet, können in Pull Requests überprüft werden und werden in die Anwendungsdatenbank materialisiert.

### Warum DSL?

| Traditioneller Ansatz | DSL-Ansatz |
|---|---|
| Architektur nur in der Datenbank gespeichert | Architektur als lesbare Textdateien gespeichert |
| Änderungen sind unsichtbar, bis sie verglichen werden | Änderungen sind als Git-Diffs sichtbar |
| Kein Überprüfungsprozess für Architekturänderungen | Änderungen können vor dem Zusammenführen überprüft werden |
| Vergangene Zustände schwer reproduzierbar | Vollständige Versionshistorie über Git |
| Datenbankabhängig | Portables Textformat |

### DSL-Formatübersicht

DSL-Dokumente verwenden das `.taxdsl`-Format. Ein Dokument besteht aus einem optionalen `meta`-Block, gefolgt von geschweiften Klammer-Blöcken für Elemente, Relationen, Anforderungen, Zuordnungen, Ansichten und Nachweise. Blöcke verwenden `{` `}`-Begrenzungszeichen und Eigenschaften verwenden die `key: value;`-Syntax.

**Beispieldokument:**

```
meta {
  language: "taxdsl";
  version: "2.0";
  namespace: "mission.hospital-comms";
}

element CP-1023 type Capability {
  title: "Communication and Information System Capabilities";
  description: "Ability to provide communication and information systems";
  taxonomy: "Capabilities";

  x-owner: "CIS";
  x-criticality: "high";
}

element BP-1327 type Process {
  title: "Enable";
  description: "Enablement of operations";
  taxonomy: "Business Processes";
}

relation CP-1023 REALIZES BP-1327 {
  status: accepted;
  confidence: 0.83;
  provenance: "manual";
}

requirement REQ-001 {
  title: "Integrated communication platform for clinical staff";
  text: "Provide integrated communication and information services for hospital staff across all departments";
}

mapping REQ-001 -> CP-1023 {
  score: 0.92;
  source: "llm";
}

view hospital-comms-overview {
  title: "Hospital Communications Architecture Overview";
  include: CP-1023;
  include: BP-1327;
  layout: layered;
}
```

### Blocktypen

| Block | Header-Syntax | Beschreibung |
|---|---|---|
| `meta` | `meta {` | Dokument-Metadaten: Sprache, Version, Namensraum |
| `element` | `element <ID> type <TypeName> {` | Architekturelement; die ID muss ein gültiger Taxonomie-Code aus der Arbeitsmappe sein |
| `relation` | `relation <SourceID> <RelType> <TargetID> {` | Gerichtete Beziehung zwischen zwei Elementen |
| `requirement` | `requirement <ID> {` | Text einer Geschäftsanforderung |
| `mapping` | `mapping <ReqID> -> <ElementID> {` | Zuordnung einer Anforderung zu einem Element mit Bewertung |
| `view` | `view <ID> {` | Benannte Teilmenge von Elementen zur Diagrammerstellung |
| `evidence` | `evidence <ID> {` | Unterstützender Nachweis für eine Beziehung; Ziel wird über die Eigenschaft `for-relation` angegeben |
| `source` | `source <ID> {` | Quellartefakt-Identität (Vorschrift, Dokument usw.) |
| `sourceVersion` | `sourceVersion <ID> {` | Konkrete Version/Snapshot einer Quelle |
| `sourceFragment` | `sourceFragment <ID> {` | Nachverfolgbares Fragment innerhalb einer Quellversion |
| `requirementSourceLink` | `requirementSourceLink <ID> {` | Verknüpft eine Anforderung mit ihren Quellen |

### Elementtypen

| Typname | Taxonomie-Wurzel | Beschreibung |
|---|---|---|
| `Capability` | CP | Eine abgegrenzte, ergebnisorientierte Fähigkeit |
| `Process` | BP | Geschäftsprozess |
| `CoreService` | CR | Kerndienst (SOA) |
| `COIService` | CI | Community-of-Interest-Dienst |
| `CommunicationsService` | CO | Kommunikationsinfrastruktur |
| `UserApplication` | UA | Benutzeranwendung |
| `InformationProduct` | IP | Strukturiertes Informationsprodukt |
| `BusinessRole` | BR | Organisatorische Rolle |

### Beziehungstypen

Siehe [§15 Referenz der Beziehungstypen](#15-relation-types-reference) für die vollständige Liste der 12 Beziehungstypen und deren Kompatibilitätsregeln.

### Quell-Provenienz in der DSL

Anforderungen können mit ihrem Ursprung über Provenienz-Blöcke verknüpft werden.
Dies ermöglicht die Rückverfolgbarkeit von Architekturentscheidungen bis zum
ursprünglichen Quellmaterial.

#### Quellartefakt

```text
source SRC-001 {
  type: "REGULATION";
  title: "Verwaltungsvorschrift Beispiel";
  canonicalIdentifier: "VV-2026-001";
  canonicalUrl: "https://example.gov/vv/2026/001";
  originSystem: "gov-portal";
  language: "de";
}
```

Unterstützte `type`-Werte: `BUSINESS_REQUEST`, `REGULATION`, `FIM_ENTRY`,
`UPLOADED_DOCUMENT`, `EMAIL`, `MEETING_NOTE`, `WEB_RESOURCE`, `MANUAL_ENTRY`,
`LEGACY_IMPORT`.

#### Quellversion

```text
sourceVersion SRCV-001 {
  source: "SRC-001";
  versionLabel: "2026-04-01";
  retrievedAt: "2026-04-15T09:32:00Z";
  effectiveDate: "2026-04-01";
  mimeType: "application/pdf";
  contentHash: "sha256:abc123...";
}
```

#### Quellfragment

```text
sourceFragment SFR-001 {
  sourceVersion: "SRCV-001";
  sectionPath: "Kapitel 2 > Abschnitt 2.1";
  paragraphRef: "§ 4 Abs. 2";
  pageFrom: 3;
  pageTo: 3;
  text: "Die Behörde muss sicherstellen, dass ...";
  fragmentHash: "sha256:def456...";
}
```

#### Anforderungs-Quell-Verknüpfung

```text
requirementSourceLink RSL-001 {
  requirement: "REQ-001";
  source: "SRC-001";
  sourceVersion: "SRCV-001";
  sourceFragment: "SFR-001";
  linkType: "EXTRACTED_FROM";
  confidence: 0.91;
  note: "Automatisch extrahiert aus Verwaltungsvorschrift-Parser";
}
```

Unterstützte `linkType`-Werte: `IMPORTED_FROM`, `EXTRACTED_FROM`, `QUOTED_FROM`,
`DERIVED_FROM`, `CONFIRMED_BY`, `REFERENCES`.

### Erweiterungsattribute

Jede Eigenschaft, die mit `x-` beginnt, wird als **Erweiterungsattribut** behandelt. Erweiterungen bleiben bei Round-Trips erhalten und werden nicht validiert — sie bieten einen benutzerdefinierten Erweiterungsmechanismus:

```
element CP-1023 type Capability {
  title: "Communication and Information System Capabilities";

  x-owner: "CIS";
  x-criticality: "high";
  x-lifecycle: "target";
}
```

### Serialisierungsgarantien

Der DSL-Serializer erzeugt **deterministische, Git-Diff-freundliche** Ausgaben:

| Eigenschaft | Garantie |
|---|---|
| **Block-Reihenfolge** | Sortiert nach Art (Elemente → Beziehungen → Anforderungen → Zuordnungen → Ansichten → Nachweise), dann nach primärer ID innerhalb jeder Art |
| **Eigenschafts-Reihenfolge** | Kanonische Reihenfolge pro Blockart (z. B. title → description → taxonomy für Elemente) |
| **Erweiterungs-Reihenfolge** | Alphabetisch sortiert nach bekannten Eigenschaften, getrennt durch eine Leerzeile |
| **Escape-Sequenzen** | `\"` und `\\` in Zeichenketten für Sonderzeichen |
| **Round-Trip-Stabilität** | `parse → serialize → parse → serialize` erzeugt immer identische Ausgaben |

Diese Garantien bedeuten, dass **dieselbe Architektur immer zum selben Text serialisiert wird**, unabhängig von der Reihenfolge, in der Elemente hinzugefügt wurden. Git-Diffs zeigen nur tatsächliche semantische Änderungen.

### DSL-Editor-Panel

Der DSL-Editor-Tab in der Anwendung bietet eine vollwertige Code-Bearbeitungsoberfläche auf Basis von **CodeMirror 6**:

1. **Syntaxhervorhebung** — DSL-Schlüsselwörter (`element`, `relation`, `meta`, `view`), Taxonomie-Codes, Beziehungstypen und Eigenschaftsnamen werden farblich hervorgehoben
2. **Autovervollständigung** — Kontextbezogene Vorschläge erscheinen während der Eingabe: Block-Schlüsselwörter, Elementtypen, Beziehungstypen und Taxonomie-Codes
3. **Live-Validierung** — Fehler und Warnungen vom serverseitigen Validator werden inline mit roten/gelben Markierungen im Randbereich angezeigt
4. **Aktuellen Stand laden** öffnet die gewählte Architektur, Bearbeitungsrevision oder den Git-Checkpoint als Projekt-DSL. Bewusst aufgenommene Einzelobjekte, Pakete, Sichten, Zuordnungen, Nachweise und Erweiterungen bleiben enthalten. **Vollständigen Katalog exportieren** lädt den Gesamtkatalog als separate Datei. Bei älteren Revisionen bleibt eine ungeklärte Katalogquelle als solche gekennzeichnet. **Mit aktuellem Katalog vergleichen** ergänzt dessen Generation als eigenen Vergleich im Entwurf. Zum Speichern den Entwurf committen.
5. **Edit** — Bearbeiten Sie den DSL-Text direkt im Editor
6. **Validate** — Prüft die DSL auf Fehler und Warnungen
7. **Format** — DSL in kanonischen Stil formatieren (Shift+Alt+F)
8. **Commit** — Speichert Änderungen im Git-gestützten Repository mit einer Commit-Nachricht
9. **Branch management** — Erstellen von Branches, Cherry-Pick und Merge

#### Syntaxhervorhebung

Der DSL-Editor verwendet farbcodierte Syntaxhervorhebung für alle Token-Typen im hellen und dunklen Modus:

| Element | Farbe (Hell) | Farbe (Dunkel) | Beispiel |
|---|---|---|---|
| Block-Schlüsselwörter | **Lila** fett | Lila | `element`, `relation`, `meta` |
| Domain-Typen | **Orange** | Gelb | `Capability`, `Service` |
| Beziehungstypen | **Rot** fett | Rot | `REALIZES`, `SUPPORTS` |
| Eigenschaftsnamen | **Teal** | Grün | `title:`, `description:` |
| Zeichenketten | **Grün** | Grün | `"Secure Voice"` |
| Taxonomie-Codes | **Blau** | Blau | `CP-1023`, `BP-1327` |
| Zahlen | **Cyan** | Cyan | `0.85` |
| Statuswerte | **Orange** | Orange | `accepted`, `proposed` |
| Kommentare | **Grau** kursiv | Grau | `# Kommentar` |
| Klammern | **Schiefergrau** | Grau | `{`, `}` |

#### Autovervollständigung

Kontextbezogene Vorschläge erscheinen während der Eingabe:

| Kontext | Vorschläge |
|---|---|
| Zeilenanfang | Block-Schlüsselwörter: `element`, `relation`, `meta`, `view`, … |
| Nach `element <ID> type ` | Domain-Typen: `Capability`, `Service`, `Process`, … |
| Nach `element ` | Taxonomie-Codes aus dem Katalog (dynamisch geladen) |
| Nach `relation <ID> ` | Beziehungstypen: `REALIZES`, `SUPPORTS`, `USES`, … |
| Innerhalb eines Blocks | Eigenschaftsschlüssel: `title:`, `description:`, `status:`, … |
| Nach `status: ` | Statuswerte: `accepted`, `proposed`, `provisional`, `rejected` |
| Nach `confidence: ` | Numerische Vorschläge: `0.0`, `0.1`, …, `1.0` |
| Nach `provenance: ` | Herkunftswerte: `manual`, `llm-inferred`, `imported`, `propagated` |

Drücken Sie **Strg+Leertaste**, um die Autovervollständigung manuell auszulösen.

![DSL-Editor-Panel](../images/34-dsl-editor-panel.png)

Nach dem Akzeptieren von Vorschlägen enthält die exportierte DSL `relation`-Blöcke neben `element`-Blöcken und zeigt das vollständige Architekturdatenmodell:

![DSL-Editor mit Beziehungen](../images/40-dsl-editor-with-relations.png)

### Versionskontrolle

Die Anwendung speichert akzeptierte Editoroperationen dauerhaft und getrennt von ausdrücklichen **Git-Checkpoints**. Git-Objekte und Referenzen verwenden das konfigurierte datenbankgestützte Repository; ein externer Git-Server ist optional. Ungespeicherte Eingabe, akzeptierte semantische Operation, Git-Commit und unveränderlicher Analysesnapshot sind verschiedene Zustände.

Sie interagieren mit der Versionskontrolle über die grafische Benutzeroberfläche — es ist nicht notwendig, Git-Befehle zu verwenden. Die wichtigsten Konzepte:

- **Branches** — Verwenden Sie Branches, um mit Architekturänderungen zu experimentieren, ohne die Hauptversion zu beeinflussen. Sie können Branches wechseln, neue erstellen und zusammenführen.
- **Commits** — Jedes Mal, wenn Sie eine Version speichern oder im DSL-Editor committen, wird ein Snapshot aufgezeichnet. Sie können Commits jederzeit durchsuchen, vergleichen, wiederherstellen oder rückgängig machen.
- **Rückgängig / Wiederherstellen** — Im Versionen-Tab setzt Branch-Undo den ausgewählten Branch auf den Elterncommit zurück. Persönliches Editor-Undo protokolliert dagegen eine semantische Gegenoperation und erhält das Journal; Abhängigkeiten können sie verhindern. Restore erzeugt einen neuen Checkpoint aus ausgewähltem früherem Inhalt. Prüfen Sie Kontext und Bestätigung; dies ist keine installationsweite Backup-Wiederherstellung.

Für Details zur schrittweisen Verwendung dieser Funktionen siehe [§12 Versionen-Tab](#12-versions-tab) unten.

> 📖 Für eine umfassende Anleitung zu Branching, Merge-Vorschauen, Konflikterkennung, Aktualitätsverfolgung und der vollständigen Git-REST-API siehe **[Git Integration](GIT_INTEGRATION.md)**.

### Materialisierung

**Geltungsbereich:** Materialisierung aktualisiert die ausgewählte berechtigte Repository-/Workspace-Projektion, nicht sämtliche Beziehungen der Installation. Prüfen Sie Ziel und Vorschau vor der Übernahme; den semantischen Editorvertrag erläutert der [Architektureditor](ARCHITECTURE_EDITOR.md).

Wenn Sie die DSL bearbeiten und Änderungen committen, baut die **Materialisierung** die Datenansicht dieses Workspaces auf, die unter anderem der Relations Browser verwendet. Sie befüllt nicht den primären Katalog des Graph Explorers und verändert keinen bestehenden unveränderlichen Analysesnapshot.

- **Vollständige Materialisierung** ersetzt die Beziehungen der ausgewählten berechtigten Projektion durch den Inhalt der DSL.
- **Inkrementelle Materialisierung** wendet nur die Unterschiede (Delta) zwischen dem aktuellen Datenbankzustand und der DSL an, was bei großen Modellen schneller ist.

Beide Optionen sind im DSL-Editor-Panel verfügbar. Nach der Materialisierung wird die Git-Statusleiste oben auf der Seite aktualisiert und zeigt an, dass die Projektion **aktuell** (synchron) ist.

### Hypothesen

Wenn die KI eine Geschäftsanforderung analysiert, generiert sie **Hypothesen** — vorläufige Beziehungen, die Ihre Überprüfung benötigen, bevor sie dauerhaft werden:

1. Die KI schlägt eine Beziehung vor (z. B. „CP-1023 REALIZES BP-1327").
2. Sie überprüfen diese im **Relations**-Tab mit den Schaltflächen Accept / Reject.
3. **Akzeptierte** Hypothesen werden als Architekturbeziehungen im ausgewählten Workspace gespeichert. Prüfen Sie diesen Workspace-Kontext; der Graph Explorer des primären Katalogs hat einen getrennten Umfang.
4. **Abgelehnte** Hypothesen werden als abgelehnt markiert und von zukünftigen Exporten ausgeschlossen.

### Commit-Verlauf durchsuchen

Sie können den vollständigen Commit-Verlauf direkt im Versionen-Tab durchsuchen. Die Suche umfasst:

- **Commit-Nachrichten** — Finden Sie Commits anhand der Beschreibung (z. B. „Review-Runde 2").
- **Geänderte Elemente** — Finden Sie alle Commits, die ein bestimmtes Element oder eine Beziehung betroffen haben.

Siehe [§12 Versionen-Tab](#12-versions-tab) für die Verwendung der Suche in der GUI.

---

<a id="12-versions-tab"></a>
<a id="guide-section-19"></a>
## 12. Versionen-Tab

Die Versionsansicht bietet eine visuelle Oberfläche zum Durchsuchen, Verwalten und Zurücksetzen von Architekturversionen. Öffnen Sie **Ansicht → Versionsverlauf**.


### Branch-Auswahl

Oben rechts im Versionen-Tab sehen Sie ein **Branch**-Dropdown. Dieses zeigt alle verfügbaren Branches im Architektur-Repository an.

- **Wählen Sie einen Branch**, um dessen Commit-Verlauf anzuzeigen.
- Der Standard-Branch ist `draft` — hier werden neue Architekturänderungen gespeichert.
- Wenn Sie Varianten-Branches erstellt haben (z. B. zum Experimentieren), können Sie hier zwischen ihnen wechseln.

### Verlaufszeitachse

Der **🕓 History**-Unter-Tab zeigt eine Zeitachse aller Commits auf dem ausgewählten Branch. Jeder Eintrag zeigt:

- **Commit-Nachricht** — Was geändert wurde (z. B. „Baseline nach Review-Runde 2").
- **Zeitstempel und Autor** — Wann und von wem die Änderung vorgenommen wurde.
- **Kurze Commit-ID** — Eine 7-stellige Kennung für den Commit (z. B. `a3f8c2d`).

Jeder Zeitachseneintrag hat vier Aktionsschaltflächen:

| Schaltfläche | Aktion |
|---|---|
| **👁 View** | Öffnet ein Modal, das den vollständigen DSL-Text dieser Version anzeigt |
| **🔍 Compare** | Zeigt einen Diff zwischen dieser Version und dem aktuellen HEAD |
| **↩ Restore** | Ersetzt den aktuellen Zustand durch diese Version (erstellt einen neuen Commit) |
| **❌ Revert** | Erstellt einen neuen Commit, der die durch diesen bestimmten Commit eingeführten Änderungen rückgängig macht |

### Letzte Änderung rückgängig machen

Oben im Versionen-Tab entfernt die Schaltfläche **↩ Undo last change** den letzten Commit aus dem Branch-Verlauf. Dies ist nützlich, wenn Sie einen Fehler gemacht haben und schnell einen Schritt zurückgehen möchten.

- Der Text neben der Schaltfläche zeigt die Nachricht des letzten Commits, damit Sie wissen, was Sie rückgängig machen.
- Vor der Ausführung erscheint ein Bestätigungsdialog.

### Eine benannte Version speichern

Klicken Sie auf den Unter-Tab **💾 Save Version**, um einen benannten Snapshot des aktuellen Architekturzustands zu erstellen.

![Versionen-Tab — Version speichern](../images/42-versions-tab-save.png)

1. Geben Sie einen **Titel** ein (erforderlich) — zum Beispiel „Baseline nach Review-Runde 2".
2. Fügen Sie optional eine **Beschreibung** mit weiteren Details zu den Änderungen hinzu.
3. Klicken Sie auf **💾 Save Version**.
4. Eine Erfolgsmeldung mit der Commit-ID bestätigt, dass die Version gespeichert wurde.

Dies entspricht einem Git-Commit mit einer beschreibenden Nachricht. Sie können diese Version später in der Verlaufszeitachse finden und bei Bedarf wiederherstellen.

### Zeitachse aktualisieren

Klicken Sie auf die Schaltfläche **🔄 Refresh** in der Kopfzeile der Verlaufskarte, um die Zeitachse neu zu laden. Dies ist nützlich, wenn ein anderer Benutzer oder Prozess Änderungen vorgenommen hat.

### Varianten-Browser

Klicken Sie auf den Unter-Tab **🔀 Variants**, um alle Architektur-Varianten-Branches anzuzeigen. Jede Variante zeigt:

![Varianten-Browser-Tab](../images/47-variants-browser-tab.png)

- **Branch-Name** — Der Name der Variante (z. B. `feature-voice-services`)
- **Letzter Commit** — Die neueste Änderung auf dieser Variante
- **Commit-Anzahl** — Wie viele Commits auf der Variante existieren

Verfügbare Aktionen für jede Variante:

| Schaltfläche | Aktion |
|---|---|
| **Switch** | Wechselt zu dieser Variante zur Bearbeitung (öffnet einen neuen Kontext) |
| **Compare** | Vergleicht die Variante mit einem anderen Branch (semantischer Diff) |
| **Merge** | Führt Änderungen dieser Variante in den aktuellen Branch zusammen |
| **🗑 Delete** | Löscht den Varianten-Branch (geschützte Branches `draft`, `accepted`, `main` können nicht gelöscht werden) |

Um eine neue Variante zu erstellen, klicken Sie auf **+ New Variant** in der Kopfzeile der Karte. Dies öffnet ein Modal, in dem Sie den Variantennamen eingeben. Die neue Variante wird vom aktuellen Branch abgezweigt.

![Modal zur Variantenerstellung](../images/46-variant-creation-modal.png)

### Prüfbefunde im Branch-Vergleich

Wählen Sie unter **Varianten** die Aktion **Vergleichen**. Wählen Sie links die
Quelle und rechts das Ziel. Lassen Sie ein Commit-Feld leer, um den aktuellen
HEAD des jeweiligen Branches zu verwenden. Der Vergleich zeigt die
vollständigen IDs der beiden verwendeten Git-Commits.

Unter **Alle** oder **Beziehungen** erscheint ein Prüfbefund, wenn der
Ziel-Commit die Richtung einer Beziehung umkehrt, die im Quell-Commit eine
gültige Anforderungsprüfung stützt. Der Befund zeigt beide
gerichteten Beziehungen und die geprüften unveränderlichen
Anforderungsversionen. Unter **SHA-256 der geprüften Version** steht der
Inhaltshash. Eine umgekehrte Beziehung ergibt auch dann nur einen Befund, wenn
mehrere geprüfte Versionen dieselbe Beziehung verwenden.

Reine Formatierungsänderungen erscheinen unter **DSL-Diff anzeigen** und
erzeugen keinen Prüfbefund.

### Varianten löschen

Nicht-geschützte Varianten-Branches können mit der Schaltfläche **🗑 Delete** gelöscht werden. Vor dem Löschen erscheint ein Bestätigungsdialog. Geschützte Branches (`draft`, `accepted`, `main`) können nicht gelöscht werden — die Löschen-Schaltfläche erscheint bei diesen nicht.

### Zurückkopieren (Nur-Lese-Kontexte)

Wenn Sie eine Variante im **READ-ONLY**-Modus anzeigen, erscheint eine Schaltfläche **📤 Copy Back** in der Kontextleiste. Dies ermöglicht es Ihnen, Elemente und Beziehungen selektiv aus der schreibgeschützten Variante in Ihren bearbeitbaren Arbeitsbereich zu übertragen — nützlich zum gezielten Übernehmen von Ideen aus experimentellen Branches.

### Merge-Vorschau

Bevor eine Merge-Operation ausgeführt wird, wird ein **Merge-Vorschau-Modal** angezeigt. Dieses Modal zeigt:
- Die **Quell**- und **Ziel**-Branches
- Ob der Merge ein **Fast-Forward** wäre (keine Konflikte möglich)
- Ob **Konflikte** erwartet werden
- Eine **Proceed**-Schaltfläche (wenn der Merge sicher ist) oder eine Nachricht, die den Konflikt erklärt

Dies ersetzt die bisherigen Browser-`confirm()`-Dialoge durch ein informativeres Bootstrap-Modal.

### Cherry-Pick-Vorschau

Ebenso wird vor dem Cherry-Picking eines Commits ein **Cherry-Pick-Vorschau-Modal** angezeigt:
- Der **Commit**, der cherry-gepickt wird, und der **Ziel-Branch**
- Ob die Operation sauber durchgeführt werden kann
- Eine **Proceed**-Schaltfläche oder Konfliktwarnung

### Merge-Konflikte lösen

Wenn ein Merge oder Cherry-Pick nicht automatisch abgeschlossen werden kann (beide Seiten haben denselben DSL-Inhalt geändert), öffnet sich das **Modal zur Merge-Konfliktlösung**. Es bietet:

- **Nebeneinander-Ansicht**: „Ours" (Inhalt des Ziel-Branches) und „Theirs" (Inhalt des Quell-Branches/Commits)
- **Schnellaktionen**: Schaltflächen **Use Ours** und **Use Theirs**, um eine Seite vollständig zu übernehmen
- **Manuelle Bearbeitung**: Ein Textfeld, in dem Sie den endgültigen aufgelösten Inhalt erstellen
- **Resolve & Commit**: Committet den aufgelösten Inhalt in den Ziel-Branch

Cherry-Pick-Konflikte verwenden dasselbe Modal mit einem Cherry-Pick-spezifischen Titel.

Die Cherry-Pick-Vorschau zeigt die geplante Operation.

Nach der Auflösung bestätigt eine Erfolgs-Toast-Benachrichtigung die Operation.

### Synchronisation mit dem gemeinsamen Repository

Klicken Sie auf den Unter-Tab **🔄 Sync**, um die Synchronisation zwischen Ihrem Arbeitsbereich und dem gemeinsamen Team-Repository zu verwalten:

- **Sync from Shared** — Zieht die neuesten Änderungen vom gemeinsamen `draft`-Branch in Ihren Arbeitsbereich-Branch. Dies entspricht einem `git merge` vom gemeinsamen Branch.
- **Publish to Shared** — Überträgt Ihre Arbeitsbereichsänderungen auf den gemeinsamen Branch. Dies entspricht einem `git merge` in den gemeinsamen Branch.

Das Synchronisationsstatus-Panel zeigt:
- **Sync-Status** — `UP_TO_DATE` (synchron), `BEHIND` (gemeinsames Repository hat neuere Änderungen), `AHEAD` (Sie haben unveröffentlichte Änderungen) oder `DIVERGED` (beide haben Änderungen)
- **Anzahl unveröffentlichter Commits** — Anzahl Ihrer Commits, die noch nicht im gemeinsamen Repository veröffentlicht wurden
- **Letzte Sync-/Publish-Zeitstempel** — Wann Sie zuletzt synchronisiert oder veröffentlicht haben

### Divergierten Zustand auflösen

Wenn der Synchronisationsstatus **DIVERGED** anzeigt, erscheint eine Schaltfläche **Resolve…** neben dem Status-Badge. Ein Klick darauf öffnet das **Modal zur Auflösung divergierter Synchronisation** mit drei Strategien:

| Strategie | Beschreibung |
|---|---|
| **🔀 Merge** | Versucht, gemeinsame Änderungen in Ihren Branch zusammenzuführen. Kann fehlschlagen, wenn Konflikte bestehen. |
| **📤 Keep Mine** | Veröffentlicht Ihre Version im gemeinsamen Repository und überschreibt die dortigen Änderungen. |
| **📥 Take Shared** | Ersetzt Ihren Branch durch die gemeinsame Version und verwirft Ihre Änderungen. |

### Benachrichtigungen über Operationsergebnisse

Alle Git-Operationen (Merge, Cherry-Pick, Publish, Sync, Branch löschen) erzeugen eine **Toast-Benachrichtigung** in der unteren rechten Ecke des Bildschirms:
- **✅ Grün** — Operation erfolgreich, mit einer Zusammenfassung
- **❌ Rot** — Operation fehlgeschlagen, mit Fehlerdetails
- **⚠️ Gelb** — Warnung (z. B. Konflikt erkannt)

Die Toast-Benachrichtigung verschwindet automatisch nach 5 Sekunden.

### Arbeitsbereich-Benutzer-Badge

Klappen Sie **Systemstatus** unter der Arbeitsbereichsnavigation auf, um das Workspace-/Benutzerbadge
anzuzeigen. Sein Text nennt den Benutzer; der Tooltip enthält Workspace und aktuellen
Branch. Git- und Kontextdetails im selben Bereich zeigen Version und Bearbeitungskontext.

---

<a id="13-git-status-and-context-bar"></a>
<a id="guide-section-20"></a>
## 13. Git-Status und Kontextleiste

Klappen Sie **Systemstatus** unter der Arbeitsbereichsnavigation auf, um Git- und Kontextdetails zum aktuellen Architekturzustand bei Bedarf anzuzeigen.

### Git-Statusleiste

Die **Git-Statusleiste** befindet sich im **Systemstatus**. Sie zeigt:


| Indikator | Bedeutung |
|---|---|
| **🔀 Branch-Name** | Der aktuell aktive Branch (z. B. `draft`) |
| **Commit-SHA** | Die Kurz-ID des letzten Commits (z. B. `a3f8c2d`) |
| **Projection: fresh / STALE** | Ob die Datenbankbeziehungen mit dem letzten Git-Commit übereinstimmen. Ein grüner Punkt bedeutet **aktuell** (synchron); ein roter Punkt bedeutet **VERALTET** (Sie müssen materialisieren). |
| **Index: fresh / STALE** | Ob der Suchindex mit dem letzten Git-Commit übereinstimmt |
| **N variants** | Wie viele Branches existieren |
| **N versions** | Gesamtanzahl der Commits auf dem aktuellen Branch |
| **Sync: Status** | Synchronisationszustand mit dem gemeinsamen Repository (synchron / hinterher / voraus / divergiert) |

Wenn die Projektion **STALE** anzeigt, bedeutet dies, dass die DSL geändert, aber noch nicht in die Datenbank materialisiert wurde. Gehen Sie zum DSL-Editor und klicken Sie auf **Materialize**, um die ausgewählte Workspace-Projektion zu aktualisieren.

### Kontext-Navigationsleiste

Die **Kontextleiste** steht auf der Analyse-/Workspace-Seite im aufgeklappten **Systemstatus**. Dieser Ausschnitt zeigt eine bearbeitbare Arbeitsversion, deren Branch und Speicherzeit sowie **Neue Variante** und **Vergleichen**. Historische Stände und Herkunftskontexte können weitere Angaben und Navigationsaktionen anzeigen.

![Kontextleiste mit bearbeitbarem Entwurf, Speicherzeit, New Variant und Compare](../images/44-context-bar.png)

Die Kontextleiste zeigt:

- **Modus-Badge** — Arbeitsversion (grün), schreibgeschützt (gelb) oder temporär (grau)
- **Branch-Name** und Speicherzeit oder Commit-ID — Welche Version Sie gerade anzeigen
- **Herkunftsindikator** — Wenn Sie von einem anderen Kontext navigiert sind, wird angezeigt, woher Sie kamen

Navigationsschaltflächen in der Kontextleiste:

| Schaltfläche | Aktion |
|---|---|
| **← Back** | Zurück zum vorherigen Kontext (wie Browser-Zurück, aber für Architekturversionen) |
| **↺ Origin** | Direkt zurück zum Ausgangspunkt der Navigation springen |
| **📤 Copy Back** | Elemente aus einem schreibgeschützten Kontext zurück in Ihren bearbeitbaren Arbeitsbereich kopieren (nur im READ-ONLY-Modus sichtbar) |
| **+ Variant** | Einen neuen Branch vom aktuellen Kontext erstellen |
| **↔ Compare** | Einen Vergleichsdialog öffnen, um zwei Branches oder Commits zu vergleichen |

---

<a id="guide-section-21"></a>
## 14. Administration

Administrationsfunktionen erfordern die passende serverseitige Rolle. Standardbenutzer verwenden ihre zugewiesenen Konten, kein gemeinsam genutztes Administratorpasswort.

> 📖 Für eine umfassende Anleitung zu allen KI-Anbietern, anbieterspezifischer Überschreibung pro Anfrage, Mock-Modus, Diagnose-API und Ratenbegrenzung siehe **[AI Providers](AI_PROVIDERS.md)**.
> Für die Verwaltung von Laufzeiteinstellungen (LLM-Einstellungen, DSL-Konfiguration, Größenbeschränkungen) siehe **[Preferences](PREFERENCES.md)**.

### KI-Statusanzeige (Systemstatus)

Das Badge im aufgeklappten **Systemstatus** zeigt die gemeldete Anbieterbereitschaft an:

| Badge | Zustand | Bedeutung |
|---|---|---|
| 🟢 **AI: [Anbietername]** | Verfügbar (grün) | KI-Analyse- und Begründungsfunktionen sind aktiv. Das Badge zeigt den aktiven Anbieter an (z. B. „Google Gemini"). |
| 🔴 **AI: Unavailable** | Nicht verfügbar (rot) | Kein LLM-API-Schlüssel ist konfiguriert. Die Schaltfläche **Analyze with AI** ist deaktiviert. Eine Inline-Warnung unterhalb der Schaltfläche erklärt, welche Umgebungsvariablen gesetzt werden müssen. |
| ⚠️ **AI: Unknown** | Fehler (gelb) | Die Statusprüfung ist fehlgeschlagen (Netzwerkfehler oder Server startet gerade). Das Badge aktualisiert sich automatisch alle 30 Sekunden. |

Wenn Sie ein rotes Badge sehen, können Sie entweder:
- Einen der LLM-API-Schlüssel (`GEMINI_API_KEY`, `OPENAI_API_KEY`, etc.) setzen und die Anwendung neu starten, oder
- `LLM_PROVIDER=LOCAL_ONNX` verwendet lokale Embeddings für unterstützte Bewertung/Suche, nicht für generative Relationsbewertung oder Neuformulierung. Offline-Betrieb erfordert zusätzlich bereitgestellte Modelle, deaktivierte Downloads und eine geprüfte Netzwerkkonfiguration; siehe [KI-Anbieter](AI_PROVIDERS.md).

Wenn die KI nicht verfügbar ist, erscheint eine **Inline-Warnmeldung** unterhalb der Analyse-Schaltfläche, die die erforderlichen Umgebungsvariablen auflistet.

### Benutzerverwaltung und Admin-Werkzeuge

Öffnen Sie **Werkzeuge → Benutzerverwaltung**, um die vorhandene
Kontenverwaltung aufzurufen. Ist die lokale Kontenverwaltung deaktiviert, erklärt
der Eintrag, dass der Betreiber sie freigeben muss oder externe Konten beim
konfigurierten Identitätsanbieter verwaltet werden. Das Menü aktiviert weder die
Kontenerstellung noch ändert es serverseitige Berechtigungen.

Weitere Admin-Werkzeuge erscheinen nur, wenn der Server die entsprechenden
Admin-Funktionen meldet. Ein separates Administrator-Passwortdialogfeld gibt es
nicht. Schlägt die Konto- oder Statusabfrage fehl, bleibt die Oberfläche gesperrt.

### LLM-Kommunikationsprotokoll

Wenn es Ihrer Admin-Rolle zur Verfügung steht, protokolliert das Panel
**LLM-Kommunikationsprotokoll** im rechten Bereich Prompts und Antworten zu
Analyseoperationen. Klappen Sie es auf, um die Einträge anzuzeigen.

### LLM-Diagnose-Panel

Das **LLM-Diagnose-Panel** (nur Admin, einklappbar) zeigt Statistiken zur LLM-Nutzung:

- Anbietername und Modellversion
- Gesamtanzahl der API-Aufrufe
- Fehleranzahl und Fehlerrate
- Durchschnittliche Antwortlatenz

Klicken Sie auf **Refresh**, um die Statistiken zu aktualisieren. Klicken Sie auf **Test Connection**, um eine Testanfrage an den LLM-Anbieter zu senden und zu bestätigen, dass er korrekt antwortet.

![LLM-Diagnose-Panel](../images/24-llm-diagnostics.png)

### Prompt-Vorlagen-Editor

Der **Prompt-Vorlagen-Editor** (nur Admin, einklappbar) ermöglicht es Ihnen, die an das LLM gesendeten Anweisungen anzupassen, ohne die Anwendung neu bereitstellen zu müssen.

1. Öffnen Sie **Prompt-Vorlagen** und wählen Sie die gewünschte Vorlage, etwa **Requirement Reuse Review** für die Wiederverwendungsprüfung.
2. Bearbeiten Sie den angezeigten Text und wählen Sie **Speichern**. Die Änderung gilt für alle Instanzen mit derselben Datenbank und bleibt nach einem Neustart erhalten.
3. Mit **Auf Standard zurücksetzen** stellen Sie den ausgelieferten Text für die ausgewählte Vorlage wieder her.

Neue Reformulierungen übernehmen die aktuellen Anweisungen für Synthese und Abgleich.
Ein gespeicherter Vorschlag verwendet bei der Wiederaufnahme seine damaligen Anweisungen.
Die [Anbieter-Dokumentation](AI_PROVIDERS.md#prompt-vorlagen-editor) beschreibt die bearbeitbaren Vorgänge und die Sicherung der Vorlagen.

![Prompt-Vorlagen-Editor](../images/25-prompt-template-editor.png)

### Einstellungen-Tab (⚙️)

Der Tab **Einstellungen** bietet eine grafische Oberfläche zur Verwaltung aller Laufzeit-Anwendungseinstellungen. Dieser Tab ist nur für Administratoren sichtbar.

> Alle Einstellungen sind **☁️ systemweit** — sie gelten global für alle Benutzer und Arbeitsbereiche. Details zu jeder Einstellung einschließlich Geltungsbereich und Standardwerten finden Sie unter **[Einstellungen](PREFERENCES.md)**.

Die Einstellungsseite ist in drei Abschnitte organisiert:

| Abschnitt | Einstellungen | Geltungsbereich |
|---|---|---|
| **🤖 LLM-Konfiguration** | RPM-Limit, Timeout, Ratenbegrenzung, Begründungsumfang | ☁️ Systemweit |
| **📈 Größenbeschränkungen** | Max. Geschäftstext, Standardwert für Architekturknoten | ☁️ Systemweit |
| **Diagramm-Konfiguration** | Auswahlrichtlinie für Architekturdiagramme | ☁️ Systemweit |

**So ändern Sie eine Einstellung:**

1. Navigieren Sie zum Tab **⚙️ Einstellungen**.
2. Ändern Sie die gewünschte Einstellung im entsprechenden Abschnitt.
3. Klicken Sie auf **💾 Speichern** — die Änderung gilt für nachfolgende Vorgänge.
4. Eine Erfolgsmeldung bestätigt das Speichern; die Änderung wird in der Audit-Spur aufgezeichnet.

**Begründungsumfang:** **Kurz** fordert einen Satz je Entscheidung, **Standard** ein bis zwei Sätze und **Ausführlich** drei bis fünf gehaltvolle Sätze mit Anforderungsbezug, Bewertungskriterien und gegebenenfalls Unsicherheiten. Bereits angenommene und wiederaufgenommene Analyseläufe behalten ihre Auswahl. Vorhandene Texte bleiben erhalten; ausführlichere neue Gründe benötigen einen neuen Analyselauf. Die genauen Vorgaben und die REST-API sind unter [Begründungsumfang der Analyse](PREFERENCES.md#begründungsumfang-der-analyse) beschrieben.

**Audit-Spur:** Klappen Sie den Abschnitt **📋 Änderungsverlauf der Einstellungen** am unteren Rand auf, um zu sehen, wer was und wann geändert hat. Jede Änderung wird als Git-Commit im separaten Repository `taxonomy-preferences` persistiert.

**Zurücksetzen:** Klicken Sie auf **↩️ Auf Standard zurücksetzen**, um alle Einstellungen auf die Werte aus `application.properties` zurückzusetzen.

---

<a id="15-relation-types-reference"></a>
<a id="guide-section-22"></a>
## 15. Referenz der Beziehungstypen

Das System verwendet 12 Beziehungstypen, die jeweils einer spezifischen Beziehung im NATO Architecture Framework (NAF) oder The Open Group Architecture Framework (TOGAF) entsprechen.

| Beziehungstyp | Bedeutung in einfacher Sprache | Standard |
|---|---|---|
| **REALIZES** | Eine Fähigkeit wird durch einen Dienst realisiert | NAF NCV-2, TOGAF SBB |
| **SUPPORTS** | Ein Dienst unterstützt einen Geschäftsprozess | TOGAF Business Architecture |
| **CONSUMES** | Ein Geschäftsprozess konsumiert ein Informationsprodukt | TOGAF Data Architecture |
| **USES** | Eine Benutzeranwendung nutzt einen Kerndienst | NAF NSV-1 |
| **FULFILLS** | Ein COI-Dienst erfüllt eine Fähigkeit | NAF NCV-5 |
| **ASSIGNED_TO** | Eine Geschäftsrolle ist einem Geschäftsprozess zugeordnet | TOGAF Org mapping |
| **DEPENDS_ON** | Ein Dienst hängt von einem anderen Dienst ab, um zu funktionieren | Technische Abhängigkeit |
| **PRODUCES** | Ein Geschäftsprozess erzeugt ein Informationsprodukt | Datenfluss |
| **COMMUNICATES_WITH** | Ein Kommunikationsdienst kommuniziert mit einem Kerndienst | NAF NSOV |
| **CONTAINS** | Ein System enthält eine Komponente (strukturelle Zugehörigkeit) | C4-Modell |
| **REQUIRES** | Eine Fähigkeit erfordert ein Informationsprodukt für die Bereitstellung | TOGAF Data Architecture |
| **RELATED_TO** | Eine allgemeine Beziehung, wenn kein spezifischer Typ zutrifft | Generischer Fallback |

---

<a id="guide-section-23"></a>
## 15a. Dokumentenimport & Quellenherkunft

### Import-Modi

Das Dokumentenimport-Panel bietet drei Modi:

| Modus | Symbol | Geeignet für | KI? |
|-------|--------|--------------|-----|
| **Kandidaten extrahieren** | 📝 | Schnelle Absatz-Extraktion | ❌ Regelbasiert |
| **KI-gestützte Extraktion** | 🤖 | Intelligente Anforderungserkennung | ✅ LLM |
| **Architektur-Mapping** | 🏛️ | Bekannte Vorschriften → Architektur | ✅ LLM |

### Dokumente importieren

Sie können Anforderungen direkt aus PDF- oder DOCX-Dokumenten importieren:

1. Im **Analyse**-Tab das Panel **📄 Dokumentenimport** aufklappen
2. Einen Import-Modus über die Optionsfelder wählen
3. Eine PDF- oder DOCX-Datei auswählen (z. B. eine Verwaltungsvorschrift)
4. Optional einen Titel und Quellentyp festlegen
5. **📄 Hochladen & Extrahieren** klicken, um das Dokument zu verarbeiten

#### Kandidaten extrahieren (Standard)

Regelbasierte Absatz-Aufteilung. Schnell, keine API-Kosten.
Am besten geeignet für die Erkundung unbekannter Dokumente.

#### KI-gestützte Extraktion

Verwendet einen spezialisierten LLM-Prompt zur Identifizierung tatsächlicher
Anforderungen. Filtert Standardtexte heraus und klassifiziert Anforderungen.

#### Direktes Architektur-Mapping

Sendet die Vorschrift direkt an das LLM zusammen mit der Taxonomie.
Gibt Architektur-Knoten-Treffer mit Konfidenz und Absatzreferenzen zurück.

### Extrahierte Kandidaten überprüfen

Nach dem Upload zeigt das System extrahierte Anforderungskandidaten:

- Jeden Kandidaten-Absatz überprüfen
- **Alle auswählen** / **Alle abwählen** für Stapeloperationen verwenden
- Irrelevante Inhalte (Kopfzeilen, Fußzeilen, Inhaltsverzeichnis) abwählen
- **🔍 Ausgewählte analysieren** klicken, um Kandidaten in den Analyse-Workflow
  zu übertragen

### Quellenherkunft

Jede Anforderung verfolgt ihre Herkunft.  Nach dem Import eines Dokuments zeigt
das Panel **🔗 Quellenherkunft**:

- Quelldokumentname und -typ
- Eindeutige Artefakt-Kennung
- Anzahl der ausgewählten Kandidaten

Für vollständige Details siehe den [Dokumentenimport-Leitfaden](DOCUMENT_IMPORT.md).

---

<a id="16-tips-and-best-practices"></a>
<a id="guide-section-24"></a>
## 16. Tipps und Best Practices

### Effektive Anforderungen formulieren

- **Seien Sie spezifisch:** Statt *„Kommunikation"* schreiben Sie *„integrierte Kommunikationsdienste für Krankenhauspersonal, die den Echtzeit-Datenaustausch zwischen Abteilungen ermöglichen"*.
- **Verwenden Sie Ihre Fachbegriffe:** Erläutern Sie Mehrdeutigkeiten und erhalten Sie den ursprünglichen Bedarf, statt für einen Katalogtreffer umzuformulieren.
- **Eine Anforderung auf einmal:** Analysieren Sie pro Sitzung eine Anforderung für sauberere, fokussiertere Ergebnisse.
- **Formulieren Sie gezielt:** Erhalten Sie notwendige Bedingungen, Ausnahmen und Abhängigkeiten; trennen Sie unabhängige Anforderungen ohne ihre Zusammenhänge zu verlieren.

### Ergebnisse interpretieren

- Prüfen Sie ausgewählten Umfang, bewertete/ungeklärte Zustände und Begründungen vor einer Rangfolge.
- Unterscheiden Sie unabhängige Wurzel-/Produkteignung von Kindgewichten, die ein Elternbudget aufteilen.
- Wenden Sie keine pauschale 25-%- oder 50-%-Grenze an; auch ein kleiner Anteil kann eine notwendige Abhängigkeit anzeigen. Ähnlichkeit oder Gewicht beweisen keine Notwendigkeit.
- Verwenden Sie **Leaf Justification** (📋), um zu verstehen, *warum* ein bestimmter Knoten hoch bewertet wurde, bevor Sie ihn in Ihre Architektur aufnehmen.

### Mit Vorschlägen arbeiten

- Führen Sie Vorschläge bald nach der Analyse durch, solange der Kontext noch frisch ist.
- Überprüfen Sie die KI-Begründung vor dem Akzeptieren; hohe Konfidenz bedeutet nicht immer korrekt.
- Lehnen Sie Vorschläge ab, bei denen die Begründung architektonisch keinen Sinn ergibt, selbst wenn der Konfidenzwert hoch ist.
- Angenommene Vorschläge werden im ausgewählten Workspace gespeichert. Prüfen Sie diesen Workspace-Kontext; Katalog-Graphabfragen enthalten dessen angenommene Vorschläge nicht automatisch.

### Exportieren

- Verwenden Sie **CSV**, um Bewertungen mit Kollegen zu teilen, die keinen Zugang zur Anwendung haben.
- Verwenden Sie **JSON**, um einen vollständigen Snapshot des Analyseergebnisses (Bewertungen + Begründungen + Anforderungstext) zu speichern, der später mit **📤 Bewertungen laden** wieder geladen werden kann.
- Verwenden Sie **Visio**- oder **ArchiMate**-Export, um Ergebnisse in Ihre Enterprise-Architecture-Werkzeuge zu integrieren.
- Für eine neue Arbeitsansicht wählen Sie vor der Analyse **Architekturansicht**. Gespeicherte Snapshots können Sie direkt aus der Projekt-Workbench exportieren.

---

<a id="17-glossary"></a>
<a id="guide-section-25"></a>
## 17. Glossar

| Begriff | Definition |
|---|---|
| **Anchor node** | Ein als direkter Trefferkandidat ausgewähltes Element und Ausgangspunkt der Architecture View; kein Nachweis, dass die Anforderung erfüllt ist |
| **Architecture DSL** | Eine textbasierte domänenspezifische Sprache (`.taxdsl`-Format) zur Beschreibung von Architekturmodellen als versionierbare, Diff-freundliche Quelldateien |
| **Architecture gap** | Eine erwartete Beziehung (gemäß der Kompatibilitätsmatrix), die in der Wissensbasis fehlt |
| **Architecture pattern** | Eine vordefinierte Kette von Beziehungstypen durch die Taxonomie (z. B. Full Stack, App Chain, Role Chain) |
| **Architecture recommendation** | Ein automatisierter Vorschlag, der bestätigte Elemente, Lückenanalyse und Kandidatenvorschläge für eine Geschäftsanforderung kombiniert |
| **Architecture View** | Ein gefilterter Teilgraph der Taxonomie, der nur die für eine bestimmte Anforderung relevanten Elemente und Beziehungen zeigt |
| **ArchiMate** | Eine offene Standard-Modellierungssprache für Enterprise Architecture, gepflegt von The Open Group |
| **C3** | Command, Control and Communications — der von dieser Taxonomie abgedeckte NATO-Funktionsbereich |
| **Capability** | Eine abgegrenzte, ergebnisorientierte Fähigkeit einer Organisation oder eines Systems (NAF, TOGAF) |
| **COI** | Community of Interest — eine Gruppe, die Informationen unter einem gemeinsamen Governance-Rahmenwerk teilt |
| **Compatibility matrix** | Ein Regelwerk, das definiert, welche Beziehungstypen zwischen Taxonomie-Wurzelpaaren gültig sind |
| **Confidence score** | Ein Wert von 0–100 %, der angibt, wie stark die KI davon überzeugt ist, dass eine vorgeschlagene Beziehung korrekt ist |
| **Coverage gap** | Ein Knoten, der Anforderungsabdeckung hat, aber erwartete architektonische Nachbarn vermissen lässt |
| **Enriched failure impact** | Ausfallwirkungsanalyse, die Anforderungsabdeckungsdaten und Risikobewertung einschließt |
| **Graph Explorer** | Das Werkzeug im Register Graph für Upstream-, Downstream- und Ausfallauswirkungs-Abfragen auf gespeicherten Beziehungen |
| **Hybrid search** | Eine Abrufstrategie, die Volltextsuche und semantische Suche kombiniert (über API verfügbar) |
| **Hypothesis** | Eine vorläufige Beziehung, die während der LLM-Analyse generiert wird und auf menschliche Überprüfung wartet, bevor sie dauerhaft wird |
| **Information Product** | Ein spezifisches, strukturiertes Ergebnis eines Geschäftsprozesses (TOGAF Data Architecture) |
| **Interactive Mode** | Ein Analysemodus, der jeweils eine Baumebene bewertet, anstatt den gesamten Baum auf einmal |
| **Leaf node** | Ein Taxonomieknoten ohne Kinder; die spezifischste Ebene der Taxonomie |
| **LLM** | Large Language Model — die KI-Komponente, die für Bewertung, Begründung und Vorschlagserstellung verwendet wird |
| **Materialization** | Aufbau der ausgewählten Workspace-Leseprojektion aus ihrem gespeicherten DSL-Modell |
| **Match Legend** | Die Farbskala im rechten Panel, die zeigt, welchem Bewertungswert jede Grünschattierung entspricht |
| **NAF** | NATO Architecture Framework — der Standard zur Beschreibung von NATO-Architekturen |
| **Pattern detection** | Prüfung, ob vordefinierte Architekturmuster im Beziehungsgraphen vollständig oder teilweise vorhanden sind |
| **Projection** | Ein benutzerspezifischer materialisierter Snapshot des DSL-Modells; wird „veraltet", wenn HEAD über den Snapshot-Commit hinausgeht |
| **Proposal** | Eine KI-generierte Kandidatenbeziehung, die im Panel „Relation Proposals" auf menschliche Überprüfung wartet |
| **Publish** | Ihren Arbeitsbereich-Branch in den gemeinsamen Integrations-Branch zusammenführen, damit Ihre Änderungen dem Team zur Verfügung stehen |
| **Relation** | Eine bestätigte, gerichtete Verbindung zwischen zwei Taxonomieknoten, die in der Wissensbasis gespeichert ist |
| **Risk score** | Eine aggregierte Metrik, die Anforderungsanzahl und Relevanz für die Ausfallwirkungsanalyse kombiniert |
| **Shared branch** | Der kanonische teamweite Branch (standardmäßig `draft` genannt), mit dem sich alle Benutzer synchronisieren |
| **Stale results** | Analysebewertungen, die nicht mehr dem aktuellen Anforderungstext entsprechen (mit gelber Warnung angezeigt) |
| **Sync** | Die neuesten Änderungen vom gemeinsamen Branch in Ihren Arbeitsbereich-Branch ziehen; das Gegenteil von „Publish" |
| **Taxonomy node** | Ein einzelnes Element im C3 Taxonomy Catalogue (Fähigkeit, Dienst, Rolle, Informationsprodukt usw.) |
| **TOGAF** | The Open Group Architecture Framework — eine weit verbreitete Enterprise-Architecture-Methodik |
| **Variant** | Ein benannter Branch im versionskontrollierten DSL-Repository, der zur Erkundung alternativer Architekturdesigns verwendet wird, ohne den gemeinsamen Branch zu beeinflussen |
| **Workspace** | Eine isolierte Bearbeitungsumgebung für jeden Benutzer, die unabhängige Kontextnavigation, Projektionsverfolgung und Branch-Isolation bietet |

---

<a id="18-troubleshooting"></a>
<a id="guide-section-26"></a>
## 18. Fehlerbehebung

### Die Schaltfläche „Analyze with AI" ist deaktiviert oder ausgegraut

**Ursache:** Kein LLM-Anbieter ist konfiguriert oder verfügbar. Prüfen Sie das KI-Status-Badge im aufgeklappten **Systemstatus**.

**Maßnahme:** Kontaktieren Sie Ihren Administrator, um die LLM-Anbieterkonfiguration zu überprüfen (`GEMINI_API_KEY`, `OPENAI_API_KEY` oder `LLM_PROVIDER=LOCAL_ONNX`).

### Die Analyse wird ausgeführt, aber alle Bewertungen sind 0 %

**Ursache:** Der Anforderungstext stimmt möglicherweise mit keinen Taxonomieknoten überein, oder es gibt ein Problem mit der LLM-Antwort.

**Maßnahme:**
1. Überprüfen Sie das **Analysis Log** (rechtes Panel, einklappbar) auf Fehlermeldungen.
2. Prüfen Sie Umfang, Bewertungsstatus sowie Modell- und Sprachunterstützung. Klären Sie Mehrdeutigkeiten, ohne den tatsächlichen Bedarf nur für passende Katalogbezeichnungen zu verändern.
3. Wenn Ihre Admin-Rolle Zugriff gewährt, prüfen Sie die aufgezeichneten Analysedetails im **LLM-Kommunikationsprotokoll**.

### Export-Schaltflächen sind nicht sichtbar

**Ursache:** Export-Schaltflächen erscheinen nur nach einer abgeschlossenen Analyse mit Bewertungen größer null.

**Maßnahme:** Führen Sie zuerst eine Analyse durch, oder verwenden Sie **📤 Bewertungen laden**, um eine zuvor gespeicherte JSON-Analysedatei zu importieren. Wenn Bewertungen vorhanden sind, aber die Schaltflächen weiterhin fehlen, versuchen Sie, die Seite zu aktualisieren und die Analyse erneut auszuführen.

### Die Visio- oder ArchiMate-Exportdatei ist leer oder enthält keine Elemente

**Ursache:** Das Kontrollkästchen **Architecture View** war vor der Analyse nicht aktiviert.

**Maßnahme:** Führen Sie die Analyse erneut mit aktiviertem Kontrollkästchen **Architecture View** durch.

### Der Taxonomiebaum wird nicht geladen

**Ursache:** Der Anwendungsserver ist möglicherweise nicht verfügbar, oder es ist ein Netzwerkfehler aufgetreten.

**Maßnahme:**
1. Aktualisieren Sie die Browserseite.
2. Überprüfen Sie die Browserkonsole (F12) auf Fehlermeldungen.
3. Stellen Sie sicher, dass die Anwendungs-URL korrekt ist.
4. Kontaktieren Sie Ihren Administrator, wenn das Problem weiterhin besteht.

### Bewertungen einer früheren Analyse werden noch angezeigt, nachdem die Anforderung geändert wurde

**Ursache:** Bewertungen werden nicht automatisch gelöscht, wenn Sie den Anforderungstext bearbeiten.

**Maßnahme:** Klicken Sie erneut auf **Analyze with AI**, nachdem Sie Ihre Anforderung bearbeitet haben, um aktuelle Bewertungen zu erhalten. Die Warnung für veraltete Ergebnisse (gelber Rahmen) erinnert Sie daran, wenn angezeigte Bewertungen möglicherweise nicht mehr aktuell sind.

### Die Admin-Panels (LLM-Diagnose, Prompt-Editor usw.) sind nicht sichtbar

**Ursache:** Ihrem Konto fehlt die erforderliche Admin-Funktion oder sein Status konnte nicht bestätigt werden.

**Maßnahme:** Öffnen Sie **Werkzeuge** und prüfen Sie, ob der Admin-Eintrag verfügbar ist. Fehlt er, wenden Sie sich an den Betreiber; ein separates Administratorpasswort gibt es nicht.

### Der Graph Explorer zeigt ein „Failure Impact"-Ergebnis — ist das ein Fehler?

**Nein.** Die Ausfallauswirkungsansicht (⚠️-Schaltfläche) ist eine bewusste Funktion, kein Fehlerzustand. Sie hebt alle Knoten hervor, die betroffen wären, wenn der ausgewählte Knoten ausfällt oder entfernt wird. Verwenden Sie sie für Änderungsauswirkungs-Analysen und Risikobewertungen. Siehe [Abschnitt 8 — Graph Explorer](#8-den-graph-explorer-verwenden) für alle Details.

![Ausfallauswirkungsbeispiel ohne verbundene Katalogelemente](../images/22-graph-explorer-failure.png)

<a id="guide-section-27"></a>
## Gespeicherte Neuformulierungsangebote und Entscheidungsfragen

Die Analyseseite zeigt **Nächste Schritte**, **Anforderung neu formulieren…** und **Architektur-Lupe**. Die Lupe ist zusätzlich in der Architekturansicht erreichbar. Bei Teilergebnissen erscheint **Offene Bewertungen klären**, bei geändertem Text **Aktuelle Formulierung analysieren**. Auch nach Laufende bleiben die Nachweise zu prüfen und Änderungen ausdrücklich zu übernehmen.

Die Neuformulierung öffnet die gespeicherte Projektanforderung und erhält einen ausdrücklich gewählten Snapshot. Bei einer Ad-hoc-Analyse öffnet sie zunächst **Als Anforderung hinzufügen**; wählen oder erzeugen Sie danach in dieser Anforderung einen passenden Snapshot. Das Speichern des Textes ordnet die Ad-hoc-Analyse nicht automatisch zu. Ungespeicherte Änderungen auf der Analyseseite werden nicht in eine bestehende Anforderung kopiert. Die Lupe öffnet den Editor im gewählten Arbeitsbereich; aktivieren Sie dort die vorhandene Untersuchungsfunktion. Vor der Navigation wird der Analyseentwurf gespeichert. Scheitert das Speichern, bleiben Sie auf der Seite.

Öffnen Sie eine gespeicherte Anforderung mit Analyse-Snapshot und erstellen Sie ein
Neuformulierungsangebot für diese Quellversion. Original, Vorschlag und Fragen sind
getrennte Ansichten; auf schmalen Bildschirmen wechseln Sie über die Reiter. Warten
Sie auf das gespeicherte Syntheseergebnis. Ein abgeschlossener Lauf liefert einen
prüfbaren Vorschlag und erteilt keine Freigabe oder Übernahme.

Beantworten Sie relevante Fragen im angebotenen Format oder stellen Sie sie
ausdrücklich zurück. „Andere“ benötigt eine Erläuterung. Bedingte Folgefragen werden
bei erfüllter Voraussetzung sichtbar. Ähnlich formulierte Fragen können verschiedene
Gegenstände oder Geltungsbereiche betreffen. Widerspricht eine Antwort dem Original,
bleiben beide sichtbar. Speichern Sie Eingaben vor dem Wechsel des Angebots; eine
Statusaktualisierung erhält ungespeicherten Text. Nach einer Antwort formuliert die
gezielte Neugenerierung die betroffenen Abschnitte neu. Geschützte manuelle Änderungen
bleiben als separat prüfbarer Kandidat erhalten. Vergleichen Sie gespeicherte
Revisionen mit ihrem Vorgänger.

Prüfen Sie in der Übernahmevorschau den genauen Text und die offenen Fragen. Erst
die ausdrückliche Bestätigung des Textes, die Kenntnisnahme der Warnungen und eine
Begründung übernehmen ihn als Entwurf. Schließen vor dem Absenden übernimmt nichts.
Starten Sie danach bei Bedarf eine neue Analyse; die bisherige Architektur bleibt
erhalten und gilt als veraltet. Ein neues Angebot übernimmt die gespeicherten
Entscheidungen samt Belegen.

Laden Sie eine gespeicherte Revision oder einen Übernahmebeleg als JSON, Markdown,
HTML oder Word herunter. Ungespeicherte Eingaben sind nicht enthalten; historische
Quelle, Entscheidungen und Architektur bleiben erhalten. Erstellen Sie für portable
Git-Historie einen eigenen Projekt-Checkpoint. Weitere Details: [Ablauf](https://github.com/carstenartur/Taxonomy/blob/main/docs/features/requirement-reformulation.md)
und [Prüfgrenzen](https://github.com/carstenartur/Taxonomy/blob/main/docs/testing/requirement-reformulation.md).

### Verteilte Fortsetzung

Wenn Artemis konfiguriert ist, verwendet die fortsetzbare Analyse dieselben dauerhaften Worker wie die gewöhnliche Analyse. Gespeicherte gültige Antworten werden ohne erneute Anbieteranfrage wiederverwendet. Die ursprüngliche Anforderung, der Arbeitsbereich mit Branch und Commit, die Kataloggeneration sowie die Anbieterkonfiguration bleiben an den gespeicherten Vorgang gebunden; geänderte Eingaben benötigen eine neue Analyse. Das Schließen der Seite bricht einen angenommenen Vorgang nicht ab. Verbinden Sie sich erneut mit dem gespeicherten Vorgang oder wählen Sie **Status aktualisieren**, um das aktuelle Ergebnis zu lesen.

Stoppt ein Worker nach einem dauerhaft gespeicherten Abfrage-START und vor einer angenommenen Antwort, lautet der Zustand **Ausgang ungewiss**. Eine erneute Zustellung pausiert, statt die Anbieteranfrage automatisch zu wiederholen. Mit **LLM-Anfrage wiederholen und fortsetzen** geben Sie diese Abfrage erneut frei; **Bereich offenlassen und fortfahren** erhält den Bereich als unbekannt. Bei einer geänderten Revision müssen Sie vor der Entscheidung aktualisieren. Ein Abbruch erhält zuvor angenommene Bewertungen und verhindert, dass späte Antworten den Vorgang wieder starten. Ein wiederhergestelltes Backup erhält die Nachweise und verlangt eine Prüfung; es stellt keine Worker-Leases wieder her und startet keine Anbieteranfragen automatisch.
