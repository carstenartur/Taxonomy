# Katalogbeziehungen vor der Auslieferung vorbereiten

Eine Standardinstallation zeigt in der Live-Vorschau bereits gerichtete Vorschläge aus der mitgelieferten Katalogausgabe. Dafür genügen die lokale Suche und das installierte Wissensmodul. Pro Vorschlag stehen die beiden C3-Elemente, die Belege aus ihren Beschreibungen, eine Begründung und die Anwendungsbedingungen zur Verfügung. Bei einem Beleg aus einem Prozesshandbuch lässt sich die genannte Ausgabe direkt an ihrer Quellenangabe erkennen. Kapitel und Seiten stehen neben dem Link zur Veröffentlichung.

## Ein konkreter Fall

Unter „Analyse“ die Geschäftsprozesse und Informationsprodukte wählen und die Live-Vorschau aktivieren. Als Anforderung beispielsweise eingeben:

> Das Kundenbeziehungsmanagement verwendet den aktuellen IT-Servicekatalog und bestehende Dienstgütevereinbarungen.

Beim Prozess **BP-1246** sind der **IT-Servicekatalog (IP-1472)** und die **Dienstgütevereinbarung (IP-1884)** mögliche Eingaben. FitSM-2 v3.0.2, PR7, nennt beide ausdrücklich. Eine vorgeschlagene Kante hat die Richtung vom Prozess zum konsumierten Informationsprodukt und den Typ `CONSUMES`. In der Detailansicht die Anwendungsbedingungen mit dem konkreten Anforderungstext abgleichen. Eine Übernahme legt einen Projektvorschlag mit ausstehender Entscheidung an.

## Betriebsabhängigkeiten prüfen

Bei `DEPENDS_ON` zeigt der Pfeil vom nutzenden Dienst auf den Dienst, den er unter der genannten Bedingung benötigt. Für die Entscheidung über einen Vorschlag helfen konkrete Gegenproben.

| Vorschlag | Wann passt er? | Wann entfällt diese Begründung? |
| --- | --- | --- |
| Authentisierung → Zertifikatsdienst (`CR-1006 → CR-1021`) | Die Anmeldung verwendet digitale Zertifikate als Identitätsnachweis und vertraut diesem Zertifikatsdienst. | Für die Anmeldung genügt ein Passwort. |
| Informationsmanagement → Datenspeicher (`CR-1038 → CR-1075`) | Das Informationsmanagement legt Informationen in einem gemeinsamen Datenspeicherdienst dauerhaft ab und ruft sie dort ab. | Die Daten verbleiben ausschließlich im lokalen Speicher der Anwendung. |
| Textkommunikation → DNS (`CR-1060 → CR-1080`) | Für die Zustellung muss der Dienst die Domänennamen der Endpunkte über DNS auflösen. | Alle Zieladressen sind direkt als IP-Adressen eingerichtet. |

Der Katalogeintrag `CR-1017` nennt Zertifikate und Passwörter als mögliche Nachweise. Ob die Anmeldung eine Onlineprüfung des Zertifikats erfordert, bleibt eine eigene Projektentscheidung.

## Abdeckung lesen

Unter „Administration“ den Abschnitt „Katalogbeziehungen vorbereiten“ öffnen. Er zeigt die Abdeckung der gebundenen Auslieferung getrennt vom lokalen Prüfstand. Der herunterladbare Quellenindex enthält die Prozesszeilen, die vorhandenen Quellenhinweise, die Zuordnungen zum untersuchten NISP-Modell und die Ausgaben, gegen die geprüft wurde.

Ein erfasster Prozess wurde beim Erstellen des Index gelesen. Ein Quellenhinweis stammt aus einer Zelle der Arbeitsmappe. Bei einer **extern belegten Beziehung** stützt eine identifizierte Stelle der angegebenen Ausgabe die redaktionelle Ableitung. Eine identische NISP-UUID ordnet dasselbe Element im externen Modell zu. Aussagen über die Anwendbarkeit im konkreten Projekt erfordern dessen Anforderungstext.

### Geprüfter Auslieferungsstand

Die Auslieferung für die C3-Arbeitsmappe vom 25. August 2025 enthält **535 gerichtete Vorschläge**, die in der Live-Vorschau ohne eigenen Modellzugang zur Verfügung stehen. 86 Vorschläge haben mindestens eine externe Belegstelle. Sie betreffen 39 verschiedene C3-Geschäftsprozesse. Für alle 86 Ein- und Ausgabeaussagen der 14 FitSM-Prozesse gibt es eine redaktionelle Begründung auf Deutsch und Englisch. 17 Aussagen sind vollständig einem gerichteten C3-Paar zugeordnet, 29 teilweise. Bei 40 Aussagen ist die Zuordnung offen.

Mit **„Alle Paare mit Rang und Prüfstatus herunterladen (TSV)“** lässt sich der gesamte Standardplan der installierten Sprachfassung ansehen. Die lexikalische Suche hat für jedes der 1.493 zulässigen Ausgangselemente die sechs am höchsten rangierenden Ziele bestimmt. Das ergibt je Sprachfassung 8.958 gerichtete Paare. Jedes steht mit Rang, englischen Namen und redaktionellem Prüfstatus in der Datei. Die Tabelle enthält auch die offenen Paare. Ein hoher Suchrang bezeichnet eine textliche Übereinstimmung. Den fachlichen Beleg für einen Vorschlag liefern die Katalogtexte und gegebenenfalls die angegebenen Prozessbeschreibungen.

| Arbeitsmappe | Vorschlag im Plan | Geprüft, Beleg reicht nicht aus | Redaktionell offen |
| --- | ---: | ---: | ---: |
| Zweisprachig (DE/EN) | 325 | 788 | 7.845 (87,6 %) |
| Englisch | 311 | 437 | 8.210 (91,6 %) |

Die beiden Fassungen können für dasselbe Ausgangselement unterschiedliche Ziele finden. Von den 535 mitgelieferten Vorschlägen liegen 325 innerhalb der zweisprachigen Rangliste. Die übrigen 210 bleiben für die Vorschau verfügbar, wenn die ausgewählten Katalogbereiche und die Anforderung dazu passen. Der Download zeigt den bei Auslieferung erreichten Stand. Die Anzeige zum lokalen Lauf zeigt den auf dieser Installation gespeicherten Fortschritt.

## Eigene Bewertungen

Wer weitere Paare bewerten möchte, kann unter „Katalogbeziehungen vorbereiten“ einen konfigurierten Anbieter wählen. In einer frischen Installation mit allen Quellwurzeln, sechs Kandidaten je Ausgangselement und rein lexikalischer Suche bleiben im zweisprachigen Plan 7.845 Paare. Eine andere Quellauswahl, Kandidatenzahl, Arbeitsmappe oder eine Suche mit Embeddings kann eine andere Arbeitsliste ergeben. Mit „Bereits redaktionell geprüfte Paare ebenfalls lokal prüfen“ nimmt eine neue Vorbereitung auch Paketvorschläge und bisher unzureichend belegte Paare auf.

- **Begrenzter Durchlauf.** Die Voreinstellung erlaubt zehn logische Modellaufrufe. Ein Aufruf kann bis zu vier Paare prüfen. Danach lässt sich die gespeicherte Vorbereitung fortsetzen.
- **Bis zum letzten offenen Paar.** Vor dem Start oder Fortsetzen „Mit dem gewählten Anbieter bis zum letzten offenen Paar weiterarbeiten (Tab geöffnet lassen)“ aktivieren. Solange der Tab geöffnet ist und der Lauf Fortschritt meldet, stößt er automatisch den nächsten Stapel an. Die Zehnergrenze entfällt. Fehler, ein bereits laufender Stapel oder eine Antwort ohne zusätzlichen Fortschritt unterbrechen die automatische Folge.
- **Pausieren und fortsetzen.** „Nach diesem Stapel stoppen“ lässt den bereits begonnenen Stapel fertig werden. Mit „Status aktualisieren“ den gespeicherten Stand abrufen, bei einem Anbieterfehler dessen Ursache beheben und mit „Vorbereitung fortsetzen“ weiterarbeiten. Der gespeicherte Arbeitsvorrat und die ursprüngliche Modellkonfiguration gelten für die Fortsetzung.

Eine kompatible lokale Entscheidung hat für das jeweilige Paar Vorrang. Die Live-Vorschau berücksichtigt die im Projekt gewählten Wurzeln und bestehende Projektentscheidungen. Die fachliche Anwendbarkeit eines Vorschlags hängt von der jeweiligen Anforderung ab.
