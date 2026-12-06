# Deployment-Checkliste

Diese Checkliste ist ein Freigabe-Gate. Ein Haken erfordert einen beobachteten Test, eine Konfigurationsaufzeichnung oder ein Prüfprotokoll.

## Datenhaltung und Wiederherstellung

- [ ] Keine In-Memory-Datenbank für persistente Produktion.
- [ ] Dateibasierte HSQLDB für kleine kontrollierte Installationen oder PostgreSQL mit freigegebenen Flyway-Migrationen und `TAXONOMY_DDL_AUTO=validate` für externe Produktion konfiguriert; MSSQL/Oracle bleiben Evaluierungsprofile.
- [ ] Lucene-Verzeichnis liegt auf persistentem Speicher.
- [ ] Benutzer, Workspace und Architekturänderung über Container-Neuerstellung erhalten.
- [ ] Datenbank-Backup einschließlich JGit-Packs/Refs und ggf. passender Lucene-Snapshot auf separater Instanz erfolgreich wiederhergestellt; bei Compose wurde das tatsächlich gemountete Projekt-Volume gesichert.

## Sicherheit

- [ ] Im lokalen Produktionslogin eindeutiges Administratorpasswort mit mindestens 16 Zeichen gesetzt und Passwortwechsel geprüft. Bei Keycloak den konfigurierten Issuer, Client, Secret und die ankommenden Rollen prüfen.
- [ ] Login-Limitierung und Audit-Logging für den gewählten Anmeldeweg geprüft.
- [ ] Swagger nicht öffentlich.
- [ ] READER, USER, ARCHITECT und ADMIN einzeln mit den vorgesehenen Berechtigungen geprüft. Der Bootstrap-Administrator besitzt mehrere Rollen und eignet sich nicht für den Test der Einzelrolle ADMIN.
- [ ] Prompts, Diagnose, Logs und Einstellungen nur für `ROLE_ADMIN`.
- [ ] Browser-POST ohne CSRF schlägt fehl; Basic-/Bearer-Client ist explizit authentifiziert.
- [ ] Import-, Dokument-, Relations-, DSL-, Git-, Kontext- und Workspace-Mutationen besitzen die vorgesehene Rolle.

## KI, Datenschutz und Supply Chain

- [ ] Provider, Modell, Region, Aufbewahrung und AV-Vertrag dokumentiert.
- [ ] Secrets liegen im Secret Store, nicht im Repository.
- [ ] Lokale Modellrevision und SHA-256 dokumentiert; Runtime-Download deaktiviert.
- [ ] SBOM und echter Vulnerability-Scan geprüft.
- [ ] `taxonomy-vex.json` nicht als Schwachstellenbewertung interpretiert (`not-assessed`).
- [ ] Container-Digest und Release-Commit dokumentiert.

## Accessibility und Ergonomie

- [ ] Authentifizierter axe-Workflow grün.
- [ ] Hauptworkflow vollständig per Tastatur geprüft.
- [ ] NVDA/JAWS und VoiceOver geprüft.
- [ ] 200-%-/400-%-Zoom, 320 CSS-Pixel und Touchbedienung geprüft.
- [ ] Tabellen-/Textalternative für Diagramme und Graphen bestätigt.
- [ ] Accessibility-Erklärung und Feedbackkontakt veröffentlicht.

## Fachliche Abnahme

- [ ] Analyse liefert nachvollziehbare Scores und Begründungen.
- [ ] Hypothesen werden im aktiven Workspace gespeichert und als parsebares TaxDSL versioniert.
- [ ] Import verwendet ohne explizite Angabe den aktiven Workspace-Branch.
- [ ] Compare, Merge, Cherry-Pick, Restore und Konfliktauflösung mit echten Daten geprüft.
- [ ] ArchiMate-, Visio-, Mermaid-, JSON- und Berichtsexporte geöffnet und validiert.

## Pilotabnahme je Organisation und Einsatzfall

Vor dem Lauf Organisation, Fachprozess, zulässige Datenklasse, Installation, Image-Digest, Katalogrevision, Modell und benötigte Zielprodukte festhalten. Die Pilotgruppe legt fachliche Muss-Ergebnisse, die erwartete Zahl gleichzeitiger Nutzer, die zulässige Wartezeit, den maximalen Datenverlust (RPO) und die Wiederanlaufzeit (RTO) fest. Mit synthetischen Daten in einer abgegrenzten Testinstallation beginnen.

| Prüfung | Durchführung und erwartetes Ergebnis | Nachweis für die Entscheidung |
|---|---|---|
| Private Projekte und Rollen | Zwei getrennte Testkonten erhalten jeweils nur Zugriff auf ihr privates Repository. In beiden ein Projekt mit gleich benannter Anforderung und verschiedenen Kenntexten anlegen. Für beide Konten den eigenen Text in Liste, Analyse und Export prüfen. Der Zugriff über einen gespeicherten Link auf das fremde Ergebnis bleibt verwehrt. READER kann die eigene freigegebene Ansicht lesen. Ein Bearbeitungsversuch als READER scheitert und die Revision bleibt erhalten. | Kontenrollen und Repository-Zuordnung, Kenntexte, Revisionen, beobachtete Antworten und Exportauszug. Öffentliche oder absichtlich geteilte Inhalte vorab kennzeichnen. [Berechtigungsmodell](SECURITY.md) |
| Modell und Datenweg | Eine synthetische Eingabe mit Kenntext über den vorgesehenen Analyseweg ausführen. Gewählten Anbieter und Modell mit der Laufdiagnose abgleichen. Browser- und Serververbindungen, Diagnoseprotokolle, Exporte, Aufbewahrung und Löschweg anhand dieses Falls prüfen. Für einen abgeschotteten Betrieb Browser und Anwendung mit gesperrtem externem Netzzugang betreiben. Lokale Embeddings und ein gegebenenfalls benötigtes generatives Modell jeweils mit ihrer eigenen Aufgabe testen. | Modellrevision, beobachtete Ziele, zulässige Datenklassen und Speicherorte festhalten. Geheimnisse und Eingabetexte aus gemeinsam genutzten Protokollen entfernen. [KI-Anbieter](AI_PROVIDERS.md) · [Datenschutz](DATA_PROTECTION.md) |
| Last, Ausfall und Wiederherstellung | Die vereinbarte Zahl gleichzeitiger Analysen im gewählten Betriebsmodus starten. Wartezeiten und Endzustände messen. Einen wartenden Auftrag abbrechen und den Abbruch prüfen. In einer isolierten Wiederherstellungsübung einen dokumentierten Stand mit Projekt, Quelle und DSL-Commit in ein frisches Ziel einspielen. Anmeldung, Rollen, Suchtreffer und Export mit dem Ausgangsstand vergleichen. | Zeitstempel der letzten wiederhergestellten Änderung und des erfolgreichen Funktionstests, gemessener Datenverlust und Wiederanlaufdauer, Soll-Ist-Vergleich. Für den vollständigen Wiederanlauf das native Verfahren der eingesetzten Datenbank verwenden. [HSQLDB](../testing/native-installation-recovery.md) · [PostgreSQL 16](../testing/native-postgresql-recovery.md) · [Mehrbenutzerbetrieb](MULTIUSER_ANALYSIS.md) |
| Fachprozess und Zielprodukte | Eine fachverantwortliche Person benennt vorab Pflichtrollen, gerichtete Beziehungen und mindestens einen Fall, in dem kein Ergebnis übernommen werden darf. Sie prüft Fundstellen, offene Vorschläge und die gespeicherte Entscheidung nach erneutem Öffnen. Jeden benötigten Export in der eingesetzten Produktversion öffnen. Rollen, Richtung und Beschriftung vergleichen. Wenn Rückimport Teil des Prozesses ist, Identitäten und Änderungen vergleichen. | Fachliche Soll-Ist-Liste, begründete Abweichungen sowie Datei, Produktversion und Ergebnis der Sichtprüfung. [Szenarioabnahme](../testing/scenario-acceptance.md) · [Produktnachweise](../qa/standards-interoperability.md) |
| Barrierefreiheit | Eine Person führt die vorgesehene Aufgabe mit Tastatur und mit der eingesetzten Screenreader-/Browserkombination bis zur Prüfung des Ergebnisses durch. In der Text- oder Tabellenansicht dieselben Rollen und Beziehungsrichtungen ermitteln wie im Diagramm. Bei verlangtem barrierefreiem PDF die erzeugte Datei auf Struktur-Tags, Lesereihenfolge und eine verständliche Textdarstellung des Diagramms prüfen. | Aufgabe, relevante Hilfsmittel und Versionen, erwartetes und beobachtetes Ergebnis sowie verbleibende Hindernisse. [Nachweismatrix](ACCESSIBILITY.md) |

Für jede Zeile **bestanden**, **fehlgeschlagen**, **offen** oder **außerhalb des vereinbarten Umfangs** eintragen. Begründung und Beleg gehören zum Status. Bei fremden privaten Daten, einem unzulässigen Modellziel oder Datenverlust oberhalb der vereinbarten Grenze den Lauf abbrechen und den betroffenen Einsatz sperren. Nach einer Korrektur denselben Fall wiederholen. Eine offene oder fehlgeschlagene Pflichtprüfung hält die Freigabe für diesen Umfang offen.

| Entscheidung | Verantwortliche Person | Ergebnis und Geltungsbereich | Nachweis, Datum |
|---|---|---|---|
| Fachliche Abnahme für den bezeichneten Prozess | | | |
| Betrieb und Wiederherstellung | | | |
| Zugriffsrechte und Datenverarbeitung | | | |
| Barrierefreiheit für die vorgesehenen Aufgaben | | | |
| Pilotbetrieb oder Produktivbetrieb für den bezeichneten Umfang | | | |

[Englische Checkliste](../en/DEPLOYMENT_CHECKLIST.md) · [Deployment-Leitfaden](DEPLOYMENT_GUIDE.md)
