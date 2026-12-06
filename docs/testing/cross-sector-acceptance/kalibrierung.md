# Kalibrierung von Messgeräten · Fachprüfung vom 6. Dezember 2026

Die Geräteverwaltung benötigt einen nachvollziehbaren Weg vom Prüfauftrag zum
Laborbefund und zur Freigabe des richtigen Geräts. Bei Überschreitung des
zulässigen Betrags kommen Sperre, Werkstattauftrag und eine neue bestandene
Prüfung hinzu. Der [Originaltext](inputs/KAL-001.txt) und der vor den Läufen
festgelegte [Prüfmaßstab](../reference-path-oracles/KAL-001.json) sind getrennt.
Die Fachprüfung verglich nach dem Lauf jeden Pflichtpunkt und jede Gegenprobe
mit dem gespeicherten Ergebnis.

| Eingefrorenes Suchprofil | Beobachtung | Aufrufe | Geprüfte Quellen | Zeit seit Start | Elemente / Kanten |
|---|---|---:|---:|---:|---:|
| v6 | Erster Snapshot | 6 | 10 | 59,382 s | 0 / 0 |
| v7 · Zielsuche für Zitate über benachbarte Passagen | Erster Snapshot | 6 | 10 | 36,199 s | 0 / 0 |
| v7 | Zweiter Snapshot desselben Auftrags | 12 | 19 | 71,264 s | 0 / 0 |

Die ersten drei Beobachtungen hatten den Status `PARTIAL`. Die offene Wahl des
Übertragungswegs blieb mit dem richtigen Zitat an den Positionen 612 bis 661
nachweisbar. Für die fünf übrigen Pflichtpunkte gab es keinen Umsetzungsbeleg.
Die Betragsgrenze, die Sperr- und Reparaturregel und die Freigabebedingung
standen bereits als offene Quellpflichten im Register. Bei keinem der geprüften
Kandidaten wurde ein Beitrag aufgenommen. Der Haupt- und der Ausnahmeweg
blieben damit fachlich offen. Es gab keine widersprechende Festlegung im
Architekturentwurf.

Die Modellantworten entstanden an einem lokalen OpenAI-kompatiblen Testendpunkt
aus den tatsächlich empfangenen Einzelanfragen. Dem antwortenden Assistenten wurde der
Prüfmaßstab nicht vorgelegt. Die veränderte Reihenfolge kann erst
eingreifen, wenn ein angenommener Beitrag eine Quellstelle zitiert und es mehrere
zugelassene Ziele gibt. Diese Voraussetzung trat in den drei Ständen nicht ein.
Ein Lauf endete während einer späteren Fortsetzung mit Verbindungsverlust. Die
beiden Zeitreihen erlauben keine Aussage über eine Beschleunigung. Die drei
Stände verwendeten Quellregisterversion 6 und enthalten die später ergänzte
Fachablaufsicht für Quellregisterversion 7 noch nicht.

## Abgeschlossener Lauf mit Fachablaufsicht

Eine weitere native Erstanalyse startete mit derselben Eingabe und separatem
Auftrag. Sechs gespeicherte Stände benötigten kumuliert 6, 12, 18, 24, 30 und
32 Modellaufrufe. Nach 201,793 Sekunden war die Prüfung aller 48 zugelassenen
Katalogkandidaten und aller 96 vorgesehenen Suchaufgaben abgeschlossen.
Der letzte Snapshot `425371cf-2b99-4a45-9426-aad104bd9caa` hatte den Status
`SUCCESS`. Die Suche meldete `searchExhausted=true`, null ausstehende und null
ungeklärte Suchaufgaben. Die Architektur enthielt **0 Elemente und 0 Beziehungen**.

Die fachliche Sicht des neuen Quellregisters weist zwei Stellen aus. Für den
Betrag von höchstens zwei Einheiten sind Voraussetzung und Freigabe getrennt
mit Originalpositionen belegt. Die Regel für einen höheren Betrag erscheint
als ganzer Bedingungssatz. Bei diesen Formulierungen identifizierte die Sicht
keine strukturierte Übergabe. Beide Stellen helfen dem Prüfer beim Lesen
des vorgesehenen Verfahrens. Für die vollständige Realisierung von regulärem
und außergewöhnlichem Geräteweg fehlen weiterhin Belege.

Die getrennte Prüfung des letzten Standes bestätigte **eine von sechs
Einzelpflichten** (die ausdrücklich offene Übertragungswahl). Fünf
Umsetzungskriterien und beide Pfade bleiben fachlich offen. Die unveränderten
Positiv- und Gegenbeispiele ergaben keine widersprechende Architekturfestlegung.
Der vollständige technische Suchlauf und die fachliche Einsatzentscheidung sind
an den gespeicherten Feldern getrennt nachprüfbar.

Die separate lexikalische Abfrage der gebündelten zweisprachigen Arbeitsmappe
bestätigte eine fachliche Grenze. Der erste Satz zum nummerierten Prüfauftrag
lieferte in BP, IP und UA keinen lexikalischen Treffer. Eine nur für Straße,
Brücke oder Tunnel beschriebene Instandhaltungsanweisung belegt keine
Reparatur eines Messgerätes. Die neue Behandlung deutscher Komposita änderte
diesen Kalibrierungsbefund nicht. In einem anderen, zuvor unbenutzten
Suchbeispiel rückte `UA-1577` für „Das Stadtarchiv benötigt eine
Textübersetzung.“ von außerhalb der ersten fünf UA-Treffer auf Rang eins.
Für das Einzelwort „Veranstaltungskalender“ wurde `UA-1168`, für „Videografik“
`UA-1433` jeweils zum einzigen Treffer in BP, IP und UA. Zuvor ergaben beide
Einzelwörter keine Treffer. Diese Ergebnisse prüfen die Kandidatensuche.

Das [Nachweispaket](KAL-001.tar.xz) enthält neun unveränderte native
Snapshots, die jeweiligen Zeitbeobachtungen und vorliegenden
Fortsetzungsantworten. Für die beiden früheren Reihen und den letzten Stand
der abgeschlossenen Reihe sind unabhängige Einzelurteile mit JSON-Verweisen
enthalten. `SHA256.json` verzeichnet
die Prüfsumme jeder dieser Dateien. Die Methode zur Auswertung mit
`ReferenceBudgetCampaignTest` steht im [Testdrehbuch](../reference-architecture-playbook.md).
Anstelle einer gemeinsamen Serie werden die Verzeichnisse `baseline/V1`,
`ranked/V1` und `kal-final/V1` jeweils einzeln ausgewertet.

## Anzeige des abgeschlossenen Prüfergebnisses

Die Anforderungsdetailseite erklärt im Reiter **Analysen** und im Reiter
**Architektur**, dass die Suche abgeschlossen ist und für den geprüften
Katalogumfang keine Architektur belegt werden konnte. Als nächsten Schritt
nennt sie den Abgleich der Quellpflichten mit dem Katalog. In Chromium 151
wurde die unveränderte API-Antwort des letzten nativen Snapshots über einen
lokalen HTTP-Server an die produktive Detailseite ausgeliefert. Der Test
öffnete beide Reiter auf Deutsch und Englisch bei 320 und 1440 Pixeln.
In allen acht Ansichten passte der Hinweis in die verfügbare Breite und es
gab keinen JavaScript-Seitenfehler. Die [acht Beobachtungen](beispiele/KAL-001-browser.json)
und die [mobile Architekturansicht](beispiele/KAL-001-architektur-mobil.png)
zeigen Wortlaut, Stand und Darstellung.
