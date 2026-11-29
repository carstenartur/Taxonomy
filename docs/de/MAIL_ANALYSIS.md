# Taxonomy-Aufträge per E-Mail

Senden Sie die Anforderung als Nachrichtentext, als Anhang oder in beiden Formen an das eingerichtete Taxonomy-Postfach. Der Betreff steuert den Auftrag. Formulierungen auf Deutsch und Englisch werden ausgewertet.

| Beispielbetreff | Ergebnis |
|---|---|
| `Vollständige Architektur als PDF und ArchiMate` | Bewertung und Relationssuche über alle verfügbaren Teiltaxonomien. Liegt eine Zeichnung vor, enthält die Mail PDF und ArchiMate. |
| `Entscheidungsbaum für Business Processes und Core Services als Word` | Entscheidungsauswertung für die Teiltaxonomien BP und CR. Die Mail enthält das Word-Dokument. |
| `Entscheidungsbaum für alle Teiltaxonomien als HTML und Visio` | Entscheidungsauswertung für alle geladenen Teiltaxonomien. |
| `Build the complete architecture and return HTML and Markdown reports` | Architekturbericht in den beiden angeforderten Formaten. |

Taxonomy wertet den Betreff mit den deutschen und englischen Namen des geladenen Katalogs aus. Der Auftrag kann mehrere Formate kombinieren. Welche davon zur Verfügung stehen, hängt von den installierten Exportern ab.

| Auftrag | Anforderbare Formate | Standard |
|---|---|---|
| Vollständige Architektur | Diagramm als PDF, SVG, Visio, ArchiMate, Structurizr, Mermaid oder Sparx-EA-Austauschpaket. Architekturbericht als Word, HTML, Markdown oder JSON. | PDF |
| Entscheidungsbaum | Entscheidungsbericht als HTML, Word, Visio, JSON oder PDF. | HTML mit der Standardinstallation |

Bei einer unvollständigen Architekturanalyse kann Taxonomy gespeicherte Bewertungen oder Berichtsbefunde auch ohne Zeichnung versenden. Haben Sie beispielsweise PDF, Word, Visio und JSON bestellt, enthält die als Teilergebnis gekennzeichnete E-Mail in diesem Fall Word und JSON. Die Nachricht nennt PDF und Visio als fehlende Zeichnungen und führt gespeicherte Rückfragen auf. Eine reine Diagrammanfrage bleibt ohne Dateianhang, wenn kein Architekturdiagramm vorliegt.

Mermaid benötigt das Mermaid-Plugin. PDF für Entscheidungsbäume setzt `taxonomy.reporting.visio-pdf.enabled=true` und den eingerichteten Visio-PDF-Konverter voraus. Taxonomy weist ein aus dem Betreff erzeugtes Kommando zurück, wenn es eine unbekannte Teiltaxonomie oder ein für diesen Auftrag nicht verfügbares Format enthält.

Unterstützte Anhänge sind PDF, DOCX, HTML, Markdown und Text. Texthaltige PDFs können direkt gelesen werden. Gescannte PDFs brauchen eine durchsuchbare Textschicht. Die Grenzen gelten für Text und Anhänge zusammen. Standardmäßig gelten 10 MiB Nachrichtengröße, acht Anhänge und 5.000 Zeichen extrahierter Anforderungstext. Die Laufzeitgrenze der normalen Taxonomy-Analyse gilt auch für E-Mail-Aufträge.

Unterstützt der Posteingangsserver IMAP IDLE, meldet er neue Nachrichten über eine offene TLS-Verbindung. Nach einem Verbindungsabbruch liest Taxonomy auch zwischenzeitlich eingetroffene Nachrichten. Ohne IDLE prüft Taxonomy das Postfach im konfigurierten Intervall (`imap.poll-interval`, standardmäßig 30 Sekunden).

Sobald Taxonomy eine Nachricht eingelesen und einen Platz reserviert hat, bestätigt es den Eingang per E-Mail mit Warteschlangenposition und persönlichem Live-Link. Eine volle Warteschlange führt zur sofortigen Ablehnung beim Einlesen. Über den Link sehen Sie den Bearbeitungsstand Ihres Auftrags und seine Position. Die Übersicht zeigt alle wartenden, laufenden und im Versand befindlichen Aufträge mit anonymen Kennungen. Sie zeigt außerdem die belegten und konfigurierten Warteplätze und den Zustand des Workers. Ein Auftrag gibt seinen Warteplatz bei Beginn der Analyse frei.

Auftragsart, Teiltaxonomien und Ausgabeformate erscheinen, sobald Taxonomy die Einstellungen ermittelt und geprüft hat. Das kann bereits während der Wartezeit geschehen. Für Ihren eigenen Auftrag erscheinen die ausgewählten Teiltaxonomien. Bei anderen Aufträgen werden nur Art, Anzahl der ausgewählten Teiltaxonomien und Ausgabeformate angezeigt. Wer den persönlichen Link besitzt, kann diese Statusangaben bis zu seinem Ablauf lesen. Betreff, Absenderadressen, Anforderungen und Exportdateien bleiben privat. Die Ergebnisse gehen als Anhänge an die zugelassene Absenderadresse. Teilstände sind in der Ergebnisnachricht gekennzeichnet.

Die geschätzte Wartezeit bezieht sich auf den Bearbeitungsbeginn. Taxonomy verwendet den Median von bis zu 32 kürzlich gemessenen erfolgreichen oder teilweise erfolgreichen Analysen innerhalb der Aufbewahrungsdauer. Die verbleibende Laufzeit einer aktiven Analyse und die bestätigten Aufträge vor dem eigenen fließen in die Schätzung ein. Liegen weniger als drei Messungen vor, fehlen Zeitangaben, ist die Verarbeitung blockiert oder dauert der aktuelle Auftrag bereits länger als die typische Laufzeit, bleibt die Schätzung offen. Nach Abschluss des eigenen Auftrags können Sie die Warteschlange bis zum Ablauf des Links weiter verfolgen.

Bestätigte Aufträge warten, bis der Katalog und der veröffentlichte Stand auf dem Standardzweig des primären Repositorys verfügbar sind. Für Ergebnisse im Versand gilt eine eigene Obergrenze in Höhe der konfigurierten Warteplätze, mindestens jedoch eins. Ist sie erreicht, bleiben weitere bestätigte Aufträge in der Warteschlange, während ausstehende Nachrichten erneut gesendet werden. Die Aufbewahrungsdauer begrenzt auch die Versandversuche.

### Extern gehostetes Statusportal

Die Bestätigung verlinkt standardmäßig die Statusseite unter `taxonomy.mail.public-base-url`. Ein separat bereitgestelltes Portal lässt sich über `taxonomy.mail.status-portal-url` oder `TAXONOMY_MAIL_STATUS_PORTAL_URL` aktivieren, beispielsweise mit `https://status.example.org/monitor/`. Mail-Empfänger benötigen Zugriff auf das Portal und von ihrem Browser aus auf die Taxonomy-Instanz. Beide Adressen müssen HTTPS verwenden. Geben Sie im Portalpfad weder Zugangsdaten noch Query oder Fragment an.

Neue Bestätigungen hängen die persönliche JSON-Statusadresse als URL-kodiertes Fragment `#status=…` an die Portaladresse an. Das Fragment bleibt beim Aufruf des Portals im Browser. Das Portal liest es und ruft den Status direkt bei Taxonomy ohne Anmeldecookies ab. Nur der konfigurierte Portalursprung erhält Lesezugriff über CORS auf den tokengebundenen Statusendpunkt. Frühere Links bleiben bis zu ihrem Ablauf gültig.

Die eigenständige Website wird aus derselben HTML-Vorlage und denselben CSS-, JavaScript- und Bilddateien wie die integrierte Statusseite erzeugt. Der Export benötigt weder eine laufende Instanz noch ein Postfach. Führen Sie im Checkout mit Java 25 aus:

```bash
./mvnw -N antrun:run@export-mail-status-portal
```

Das Verzeichnis `target/mail-status-portal/` enthält die veröffentlichungsfertigen statischen Dateien. Veröffentlichen Sie bei einem Update das neu erzeugte Verzeichnis vollständig. Änderungen an der Oberfläche gehören in `taxonomy-app/src/main/resources/`. Ein direkter Aufruf ohne Statuslink öffnet die gekennzeichnete Beispielansicht.

## Einrichtung

Die Analyse-, Architektur- und Berichtsfunktionen sowie ein KI-Anbieter für strukturierte Textantworten müssen aktiviert sein. Richten Sie ein eigenes Postfach ein, dessen Mailserver die angegebene Absenderidentität prüft. Taxonomy nimmt Aufträge nur von den ausdrücklich zugelassenen Adressen entgegen. Verwenden Sie die TLS-Ports Ihres Mailservers.

Beispiel für eine Spring-YAML-Konfiguration. Die Platzhalter für die Kennwörter werden aus der Laufzeitumgebung geladen.

```yaml
taxonomy:
  mail:
    enabled: true
    public-base-url: https://architektur.example.org/taxonomy
    allowed-senders:
      - analyseauftrag@example.org
    imap:
      host: imap.example.org
      port: 993
      username: taxonomy@example.org
      password: ${TAXONOMY_MAIL_IMAP_PASSWORD}
      folder: INBOX
      poll-interval: PT30S
    smtp:
      host: smtp.example.org
      port: 587
      username: taxonomy@example.org
      password: ${TAXONOMY_MAIL_SMTP_PASSWORD}
      from: taxonomy@example.org
    queue:
      directory: /var/lib/taxonomy/mail-analysis
      capacity: 16
      retention: PT48H
      language: de
      max-result-bytes: 15000000
```

Betreiben Sie für das Postfach einen E-Mail-Koordinator mit einem persistenten, für diese Instanz zugänglichen Verzeichnis. Das Verzeichnis hält wartende Aufträge und gespeicherte Ergebnisnachrichten über Neustarts hinweg. Bei einem Schreibfehler hält der laufende Koordinator das berechnete Ergebnis im Arbeitsspeicher und versucht den Schreibvorgang erneut. Ein Neustart vor dem Speichern kann bei lokaler Ausführung eine erneute Analyse erfordern. Auch laufende Aufträge aus einer älteren Version ohne gespeicherte Ausführungskennung können nach einem Upgrade erneut analysiert werden. In einer Installation mit mehreren Instanzen muss der öffentliche Statuspfad den Koordinator erreichen. Der Koordinator verwendet den vorhandenen Analysepfad der Anwendung. `smtp.implicit-tls: true` aktiviert implizites TLS, typischerweise mit Port 465. Für die übrigen Eingabegrenzen gibt es `max-message-bytes`, `max-attachments` und `max-requirement-characters` unter `taxonomy.mail`.
