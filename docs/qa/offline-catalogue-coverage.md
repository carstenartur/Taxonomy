# Abdeckung der vorinstallierten C3-Katalogbeziehungen

## Paketabgleich vom 14. Dezember 2026 · 535 Hypothesen

Die drei neuen Vorschläge betreffen die Anmeldung mit Zertifikaten (`CR-1006 → CR-1021`), die gemeinsame Datenhaltung (`CR-1038 → CR-1075`) und die DNS-Auflösung für Textkommunikation (`CR-1060 → CR-1080`). Ihre Bedingungen und Gegenbeispiele sind [in der Anleitung](../de/KATALOGVORBEREITUNG.md#betriebsabhängigkeiten-prüfen) beschrieben. Die UUIDs und wörtlichen Belege stimmen mit beiden Arbeitsmappen überein.

Alle drei Richtungen liegen außerhalb der jeweils sechs höchstplatzierten Ziele beider Arbeitsmappen. Die beiden Ranglisten und ihre Prüfergebnisse bleiben daher unverändert. Von den 535 Vorschlägen liegen 210 außerhalb des zweisprachigen Plans und 169 außerhalb beider Pläne. Das Prüfprotokoll enthält 1.066 Entscheidungen. Zusammen ergeben Ranglisten, Protokoll und Vorschläge 12.865 verschiedene gerichtete Paare.

Die Vorschläge betreffen 433 verschiedene Katalogelemente, davon 66 im Entwurf. 145 Vorschläge berühren mindestens einen Entwurf. 86 Vorschläge mit 39 beteiligten C3-Prozessen haben externe Belegstellen. Die SHA-256-Prüfsumme des Pakets ist `3581b0710b07ccf8b6535d99dc065e99fad4a64591ec4bb26f7c35a011736bd5`.

## Messung vom 8. Dezember 2026 · 532 Hypothesen

Beide Arbeitsmappen wurden mit dem produktiven lexikalischen Planer vollständig neu berechnet. Jede enthält 1.493 zulässige Ausgangselemente mit je sechs gerichteten Kandidaten. Der Audit vergleicht Rangfolge, Beziehungsstatus und Originalbelege mit den Paketressourcen.

| Arbeitsmappe | Paare | Mit Vorschlag | Beleg unzureichend | Redaktionell offen |
|---|---:|---:|---:|---:|
| Zweisprachiger Standard | 8.958 | 325 | 788 | 7.845 |
| Englisches Original | 8.958 | 311 | 437 | 8.210 |

Seit dem Stand mit 479 Vorschlägen sind 53 neue bedingte Beziehungen hinzugekommen. Für 84 weitere Ausgangselemente wurden alle sechs Vorschläge des zweisprachigen Plans geprüft (39 Anwendungsgruppen, 22 Rollen und 23 Dienste). Das Prüfprotokoll ist um 525 Zeilen auf 1.063 Einzelentscheidungen gewachsen. 422 der neuen Begründungen dokumentieren unzureichende Belege. Im zweisprachigen Plan sind gegenüber dem Vorstand 39 weitere Vorschläge und 419 weitere zurückgestellte Paare erfasst. Für die Standardinstallation sind damit 458 weitere Richtungen vorab entschieden.

Der zusammengeführte Audit umfasst 12.862 Einzelpaare, darunter 12.690 in mindestens einer der beiden Ranglisten. Von den 532 Vorschlägen liegen 207 außerhalb des zweisprachigen Plans. 166 davon liegen außerhalb beider Pläne. Die Vorschau kann sie über einen passenden Endpunkt finden. Insgesamt 86 Vorschläge haben externe Belegstellen mit 39 beteiligten C3-Prozessen. Der FitSM-Abgleich dokumentiert 17 vollständige, 29 teilweise und 40 offene Zuordnungen.

Ein Beispiel für einen positiven Befund ist die Datenformattransformation bei der Datenvorbereitung (`CR-1073 SUPPORTS BP-1866`). Der Prozess verlangt eine Umwandlung von Quelldaten in ein gemeinsames Format. Ein Gegenbeispiel ist die Unterstützung der Geschäftsmodellentwicklung durch eine Workflow-Anwendung (`UA-1584 → BP-1287`). Der vorgelegte Anwendungstext zum Ausführen von Arbeitsabläufen belegt diese Modellierungstätigkeit nicht.

Für jede Arbeitsmappe wird eine sortierbare TSV mit allen 8.958 Richtungen und ein kleiner Index ausgeliefert. Der reguläre Audit vergleicht alle vier Dateien mit den neu erzeugten Daten. Die Summen im Admin-Endpunkt werden für beide Ausgaben gegen die Zeilen der jeweiligen TSV getestet. Ein Oberflächentest verarbeitet 13 Anfragen bis zum Abschluss bei aktiviertem Gesamtlauf. Eine Antwort ohne zusätzlichen Fortschritt pausiert die Verarbeitung.

## Historischer Prüfstand vom 8. Dezember 2026 · 479 Hypothesen

Mit dem produktiven Planer wurden beide bereitgestellten Arbeitsmappen mit allen Wurzeln und sechs lexikalischen Kandidaten je zulässigem Ausgangselement vollständig abgeglichen. Der Audit vergleicht auch die mitgelieferten Ranglisten mit der zur Prüfung neu berechneten Rangfolge. Der ausgewertete Beziehungsbestand hat die SHA-256-Prüfsumme `ffee4587d31145df7c0196ecb3aa997768994b89ab6d2ba8618012f6e5d3858e`.

| Gerichtete Paare | Gesamt | Als Vorschlag mitgeliefert | Belege in Einzelprüfung unzureichend | Ohne dokumentierte Einzelentscheidung |
|---|---:|---:|---:|---:|
| Zweisprachiger Standardplan | 8.958 | 286 | 369 | 8.303 |
| Plan mit englischer Originalausgabe | 8.958 | 279 | 191 | 8.488 |
| In beiden Plänen | 5.226 | 240 | 187 | 4.799 |
| In mindestens einem Plan | 12.690 | 325 | 373 | 11.992 |
| Zusätzliche Einzelprüfungen außerhalb beider Pläne | 157 | 154 | 3 | 0 |

Im zweisprachigen Standardplan mit allen Wurzeln und sechs lexikalischen Kandidaten je zulässigem Ausgangselement sind 286 der 8.958 gerichteten Paare als Vorschlag mitgeliefert. Weitere 369 Paare wurden bereits anhand beider Katalogtexte redaktionell geprüft und als unzureichend belegt zurückgestellt. Bei einer neuen lokalen GUI-Vorbereitung bleiben mit den Standardeinstellungen 8.303 Paare zur Prüfung. In der Standardeinstellung entfällt die wiederholte lokale Modellbewertung dieser redaktionellen Entscheidungen. Die gesonderte Auswahl zur Neubewertung umfasst beide Gruppen. Ein übernommener Projektvorschlag behält sein eigenes Prüfverfahren. 154 weitere unterstützte Beziehungen liegen außerhalb beider Ranglisten und stehen für fachlich passende Vorschauen zur Verfügung.

Die 479 Hypothesen berühren 399 verschiedene Katalogelemente. Die Arbeitsmappe kennzeichnet 65 davon als Entwurf. 141 Vorschläge haben mindestens einen solchen Endpunkt. 86 Beziehungen sind zusätzlich aus externen Publikationen belegt. Daran sind 39 verschiedene C3-Geschäftsprozesse beteiligt. Für alle 86 Ein- und Ausgabeaussagen der 14 FitSM-Prozesse liegt eine redaktionelle Begründung auf Deutsch und Englisch vor. 17 Aussagen haben eine vollständige Zuordnung zu einem gerichteten C3-Paar, 29 sind teilweise zugeordnet. Bei 40 Aussagen ist eine Zuordnung weiterhin offen.

Unter `taxonomy-knowledge/target/catalogue-coverage/` entstehen `pairs.tsv` mit 12.847 Einzelpaaren, `summary.txt`, `literal-references.tsv` und beide neu berechneten Ranglisten unter `candidate-ranks/`. Das ausgelieferte Prüfprotokoll verknüpft C3-Codes, Feldzitate und Entscheidungsgründe.

```bash
./mvnw -pl taxonomy-knowledge -am -Dtest=BundledCatalogueCoverageAudit \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

[Release-Verfahren und Quellen](../dev/CATALOGUE_RELEASE_PREPARATION.md) · [Anwendungsfall und Bedienung](../de/KATALOGVORBEREITUNG.md) · [Geprüfte Hypothesen](../../taxonomy-knowledge/src/main/resources/data/prepared-catalogue-relations-v1.json) · [Redaktionelle Paarentscheidungen](../../taxonomy-knowledge/src/main/resources/catalogue-relations/editorial-review.tsv)

## Historischer Prüfstand vom 8. Dezember 2026 · 374 Hypothesen

Der Audit `BundledCatalogueCoverageAudit` hat mit dem produktiven Planer beide Ausgaben der C3-Arbeitsmappe vom 25. August 2025 ausgewertet. Er hat alle 374 mitgelieferten Richtungspaare gegen die beiden vollständigen Kandidatenlisten abgeglichen. Der Lauf verwendete alle Wurzeln, die lexikalische Suche und sechs Kandidaten je zulässigem Ausgangselement. Für die Orientierung ist die Richtung von Quelle zu Ziel Teil der Paaridentität. Das geprüfte Paket hat die SHA-256-Prüfsumme `42b961842b32231370ab47db5a878a939a6ebe7ed752e65fe520b903e5404600`.

| Gerichtete Paare | Gesamt | Unterstützt und mitgeliefert | Belege in Einzelprüfung unzureichend | Ohne dokumentierte Einzelentscheidung |
|---|---:|---:|---:|---:|
| Zweisprachiger Standardplan | 8.958 | 255 | 104 | 8.599 |
| Plan mit englischer Originalausgabe | 8.958 | 248 | 63 | 8.647 |
| In beiden Plänen | 5.226 | 216 | 59 | 4.951 |
| In mindestens einem Plan | 12.690 | 287 | 108 | 12.295 |
| Zusätzliche Einzelprüfungen außerhalb beider Pläne | 90 | 87 | 3 | 0 |

Die neue GUI-Vorbereitung überspringt in der Standardeinstellung die 255 veröffentlichten Paare der zweisprachigen Liste. Für die optionale lokale Prüfung verbleiben 8.703 Paare. Darunter sind auch die 104 zuvor untersuchten Richtungen mit unzureichenden Belegen. Der Audit dokumentiert diese Einschätzung für die Redaktion. Er erzeugt daraus keine lokale Projektentscheidung. Die 87 unterstützten Paare außerhalb beider Ranglisten sind wie die übrigen Paketvorschläge in der Live-Vorschau verfügbar, wenn die Endpunkte und die Anwendungsbedingungen zum Bedarf passen.

Die 374 Hypothesen berühren 363 verschiedene Katalogelemente. Die Arbeitsmappe kennzeichnet 60 dieser Elemente als Entwurf. 99 Hypothesen enthalten mindestens einen solchen Endpunkt. Externe Publikationen stützen 15 der mitgelieferten Hypothesen mit einer konkreten Belegstelle. Dabei sind sieben C3-Geschäftsprozesse vertreten. Im getrennten Quellenindex stehen alle 408 C3-Prozesse. Der FitSM-Index umfasst die 86 Eingaben und Ergebnisse aller 14 FitSM-Prozesse der verwendeten Ausgabe. Für zwölf dieser Aussagen ist eine typisierte C3-Zuordnung hinterlegt.

Mit JDK 25 lässt sich die Paarprüfung aus dem Repository-Stamm wiederholen.

```bash
./mvnw -pl taxonomy-knowledge -am -Dtest=BundledCatalogueCoverageAudit \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Der Audit schreibt `summary.txt`, `pairs.tsv` und `literal-references.tsv` unter `taxonomy-knowledge/target/catalogue-coverage/`. Die Paartabelle enthält 12.780 eindeutige gerichtete Paare einschließlich der zusätzlichen Einzelprüfungen. Über Quell- und Zielcode lassen sich die 374 positiven Zeilen den Belegen, Anwendungsbedingungen und externen Fundstellen im Paket zuordnen.

[Release-Verfahren und Quellen](../dev/CATALOGUE_RELEASE_PREPARATION.md) · [Anwendungsfall und Bedienung](../de/KATALOGVORBEREITUNG.md) · [Geprüfte Hypothesen](../../taxonomy-knowledge/src/main/resources/data/prepared-catalogue-relations-v1.json)

## Historischer Prüfstand vom 8. Dezember 2026 · 363 Hypothesen

Die folgenden Messungen, Laufzeitangaben und Testprotokolle dokumentieren die erste Erweiterung von 16 auf 363 Hypothesen. Die oben stehende Messung berücksichtigt die elf später aufgenommenen Richtungen und das Auslassen bereits veröffentlichter Paare in der neuen Vorbereitung.

Stand 8. Dezember 2026, aufbauend auf PR #1677, Commit `3d8a66fac02fbd98d713e85f849de3b129c92622`. Der Bestand enthält **363 gerichtete, fachlich begründete Hypothesen**. Die 16 ursprünglichen Einträge sind inhaltlich identisch erhalten, 347 sind hinzugekommen. Das Paket umfasst 194 verschiedene Ausgangsknoten, 217 verschiedene Zielknoten und insgesamt 361 Knoten. Sieben Endpunktpaare haben unabhängig begründete Beziehungen in beiden Richtungen. Damit sind 356 verschiedene Endpunktpaare vertreten, wenn man die Richtung außer Acht lässt.

### Gemessene Abdeckung

Gezählt wurde mit dem produktiven `CatalogueRelationCandidates.select` und den gebundenen Snapshots beider mitgelieferten Arbeitsmappen. Die Einstellungen waren alle Quellwurzeln, sechs Kandidaten pro Ausgangsknoten und lexikalische Suche ohne Embeddings. Der installierte Standard verwendet die zweisprachige Arbeitsmappe. Die Planungsfunktion berücksichtigt den englischen und den deutschen Text sowie die Hierarchie. Dadurch kann sich die Rangfolge ändern, obwohl die Originalfelder und UUIDs gleich sind.

| Menge gerichteter Paare | Anzahl | Positiv im Paket | Belege ausdrücklich als unzureichend bewertet | Ohne dokumentierte Einzelentscheidung |
|---|---:|---:|---:|---:|
| Standardsuche mit zweisprachiger Arbeitsmappe | 8.958 | 252 (2,81 %) | 104 | 8.602 |
| Gleiche Suche mit englischer Originalausgabe | 8.958 | 245 (2,73 %) | 63 | 8.650 |
| In beiden Plänen enthalten | 5.226 | 213 | 59 | 4.954 |
| Vereinigung der Pläne | 12.690 | 284 (2,24 %) | 108 | 12.298 |
| Weitere dokumentierte Einzelprüfungen außerhalb beider Pläne | 82 | 79 | 3 | 0 |

Jede der ersten beiden Zeilen ist eine eigene Messung. Die Vereinigung entfernt doppelt vorkommende gerichtete Paare. Von den ursprünglichen 16 Hypothesen lagen je zwölf im jeweiligen Sechserplan, davon elf in beiden. Die Prozentsätze messen den Anteil ausgelieferter Vorschläge im jeweiligen Plan. Die Präzision der Vorschau für einzelne Anforderungen und der Anteil aller fachlich möglichen Katalogbeziehungen erfordern andere Messungen.

Die Arbeitsmappen enthalten 2.564 Elemente mit UUID und acht zusätzliche virtuelle Wurzeln. Für 1.493 Ausgangselemente erlaubt das Standardmetamodell funktionale Richtungen. Jedes erhält in dieser Konfiguration sechs Kandidaten. Informationsprodukte haben in der Planung keine funktionale Ausgangsrichtung. Über alle konkreten Elemente gibt es 2.404.948 formal zulässige gerichtete Nicht-Selbstpaare mit mindestens einem funktionalen Typ. Eine gemeinsame Wurzel, der Eintrag in der Wurzel-CSV oder ein guter Suchrang begründen für sich allein keine einzelne Kante.

| Quellwurzel | Ausgangselemente mit Kandidaten | Paket | Davon im zweisprachigen Plan | Davon im englischen Plan |
|---|---:|---:|---:|---:|
| BP · Geschäftsprozesse | 408 | 48 | 40 | 38 |
| BR · Geschäftsrollen | 306 | 67 | 48 | 46 |
| CI · Fachdienste | 130 | 14 | 11 | 8 |
| CO · Kommunikationsdienste | 91 | 11 | 6 | 4 |
| CP · Fähigkeiten | 33 | 13 | 12 | 8 |
| CR · Kerndienste | 150 | 44 | 21 | 25 |
| IP · Informationsprodukte | 0 | 0 | 0 | 0 |
| UA · Anwendungen | 375 | 166 | 114 | 116 |

### Originalquellen und redaktionelle Prüfung

Die englische C3-Arbeitsmappe vom 25. August 2025 ist die Quelle für die fachliche Aussage über jedes konkrete Element. Jede Hypothese identifiziert beide Zeilen über Code und UUID und enthält je einen wörtlichen Auszug aus `descriptionEn`, insgesamt 726 Auszüge. Hinzu kommen Begründung und Anwendungsbedingung in Deutsch und Englisch. Alle 726 Auszüge müssen sich auch in der zweiten Arbeitsmappe wörtlich an den bezeichneten Stellen finden. Verweise und Quellenangaben der einzelnen Elemente bleiben in den Arbeitsmappen nachvollziehbar. Die Ableitung der konkreten Beziehung ist eine redaktionelle Aussage des Projekts. Die Ausgangsdaten enthalten keine autoritative Tabelle dieser 363 Einzelbeziehungen.

Die beiden Manifest-Prüfsummen sind `6b19743eff1487a76ea3e5b788d90831ba1705da31790cf58f2d69a979b14130` für die Originalausgabe und `208e38b0924bf29f16ad53cb908b4eb1943ece737f5f3398430b2463b398c487` für die zweisprachige Ausgabe. Das Manifest bindet außerdem Overlay, Relationsquelle und Standardmetamodell. Der Audit exportiert je Endpunkt Tabellenblatt, UUID, Namen in beiden Sprachen und den Status in der Arbeitsmappe. 59 verwendete Endpunkte haben dort Entwurfsstatus. Sie kommen in 88 Hypothesen vor.

1. Auf **alle 12.690** Paare der Vereinigung wurde ein reproduzierbarer Quelltextvergleich angewendet. Gesucht wurde in beiden Richtungen nach dem vollständigen englischen Titel oder Code des anderen Knotens, mit Wortgrenzen und ohne Unterscheidung der Großschreibung. 259-mal stand der Zieltitel im Quelltext, 133-mal der Quelltitel im Zieltext. Es gab keine Code-Treffer. Zusammen waren es 392 Paare. Davon sind 73 im Paket, bei 18 ist der konkrete Belegmangel dokumentiert und bei 301 fehlt eine dokumentierte Einzelentscheidung. Ein Begriff wie „Enable“ kann als gewöhnliches Verb erscheinen.
2. Für positive Entscheidungen wurden die Originalbeschreibungen auf Handlung, Gegenstand, Datenfluss oder benannte Zuständigkeit geprüft. Ein eigener Abgleich betrachtete die Richtung, die Zielhierarchie, übergeordnete Sammelbegriffe und den Entwurfsstatus. Auch explizite Dienstabhängigkeiten und fachlich passende Paare außerhalb der Sechserlisten wurden anhand beider Originaleinträge geprüft. Ein Treffer allein aktiviert keine Hypothese.
3. **26 Ausgangsknoten wurden mit allen je sechs Kandidaten einzeln geprüft.** Bei 16 ITSM-Anwendungen ergaben sich 39 positive und 57 unzureichend belegte Paare. Bei zehn ausgewählten Verwaltungsprozessen und Fähigkeiten waren es 28 positive und 32 unzureichend belegte Paare. Die Auswahl war fachlich gezielt. Zusätzlich enthält das Prüfprotokoll 16 einzelne verworfene Titel-Treffer sowie sechs nach einer Gegenprüfung verworfene Entwürfe. Paket und Prüfprotokoll belegen insgesamt 363 positive und 111 zurückgestellte Paarentscheidungen. Das Protokoll überlappt mit 67 bereits im Paket enthaltenen positiven Paaren.
4. Der Audit kennzeichnet offene Paare ausdrücklich mit `UNADJUDICATED`. `INSUFFICIENT_EVIDENCE` hält den Befund zu diesen beiden Katalogtexten fest. Beide Zustände erzeugen beim Nutzer keine lokale Bewertung und sperren keine spätere Vorbereitung. Für Aufbau und Prüfung wurden keine externen generativen Endpunkte aufgerufen.

[Originalarbeitsmappe](../../taxonomy-knowledge/src/main/resources/data/C3_Taxonomy_Catalogue_25AUG2025.xlsx) · [Zweisprachige Ausgabe](../../taxonomy-knowledge/src/main/resources/data/bilingual/C3_Taxonomy_Catalogue_25AUG2025.xlsx) · [Installiertes JSON](../../taxonomy-knowledge/src/main/resources/data/prepared-catalogue-relations-v1.json) · [Einzelentscheidungen mit Belegstellen](../../taxonomy-knowledge/src/main/resources/catalogue-relations/editorial-review.tsv)

#### Beispiele, die bei der Auswahl den Unterschied machen

| Gerichtetes Paar | Befund |
|---|---|
| `UA-1269 PRODUCES IP-1821` | Die Anwendung registriert Dienstvorfälle. Das Informationsprodukt dokumentiert den Lebenszyklus eines einzelnen Vorfalls. Die Bedingung verlangt eine eigene Erfassung für den gemeldeten Vorfall. |
| `CO-1061 COMMUNICATES_WITH UA-1508` | Der Transportmessdienst liefert Nutzungswerte für die SLA-Kontrolle. Die Anwendung verarbeitet ausdrücklich extern erhobene Messungen. Die Übergabe konkreter Transportwerte ist die Anwendungsbedingung. |
| `CP-1125 REALIZES CR-1025` | Im C3-Modell führt diese Richtung von der Fähigkeit zu dem Dienst, der ihre Budget- und Kostenverwaltungsfunktion bereitstellt. Das strikte ADMBw-Profil lässt die Richtung zu. |
| `BP-1101` und `IP-1690` | Der Zuschlag genehmigt die spätere Bestellung. Die Beschreibung belegt für diesen Prozess weder das Erstellen noch den Verbrauch einer Bestellung. Für den Vertragsabschluss `BP-1456` nennt die Quelle die Bestellung ausdrücklich als mögliches Ergebnis. |
| `UA-1526` und `CR-1165` | Die Pipeline im Serviceportfolio erfasst geplante Dienste. Der vorgeschlagene technische Dienst verarbeitet Daten in einer Pipeline. Ein gemeinsames Wort reicht für die Abhängigkeit nicht aus. |
| `BP-1072` und `IP-1158` | Der englische Produkttitel „Evaluation Reports“ ist allgemein. Der gebundene Katalog führt das Produkt unter `IP-2140` (ETEE Reports). Die Zuordnung als Bericht einer Architekturbewertung wurde verworfen. |

### Laufzeit, lokale Entscheidungen und ADMBw

Die Versionsstruktur bleibt `schemaVersion: 1` und `id: c3-starter-v1`. Die veröffentlichte Vorbereitungs-ID wird aus dem Inhalt abgeleitet. Beim Update erhält der erweiterte Bestand daher eine neue ID. Eingefrorene Analyseentscheidungen und bereits erzeugte Projektvorschläge tragen ihre Kopie des Belegs. Der erweiterte Bestand schreibt keine Projektbeziehung und keine lokale Vorbereitung in die Datenbank. Die optionale Admin-Vorbereitung behält die reguläre Planung samt Laufbudget. Die Voreinstellung von zehn begrenzt die Modellanfragen pro Bedienlauf. Ein Modellaufruf kann mehrere Paare bearbeiten. Die Offline-Vorschau erfordert keinen solchen Lauf. Ein Pakettreffer erhöht ihren Zähler für lokal abgeschlossene Bewertungen nicht.

Die Datenbankabfrage für lokale Bewertungen berücksichtigt genau die relevanten gerichteten Paare der aktiven kompatiblen Vorbereitung. Eine bereits lokal entschiedene Richtung hat Vorrang. Eine ausstehende Entscheidung lässt den Paketvorschlag sichtbar. Ein veralteter Vorschau-Import prüft den Vorrang erneut. Die Anzeige berücksichtigt außerdem Projektablehnungen, bestehende Beziehungen, Wurzelauswahl und das jeweils aktive Architekturprofil. Ein neu übernommener Vorschlag beginnt im Zustand `PENDING`.

Das strikte ADMBw-FFFmLV-Profil erlaubt bei 16 der 363 Hypothesen die konkrete Richtung und den Typ. Im Test mit echten Einträgen erscheint die Beziehung zwischen Budgetierungsfähigkeit und Finanzdienst als Vorschlag im strikten Modus. Die Beziehung zwischen Prüferrolle und Finanzprüfprozess erscheint nur im Standardprofil. Eine anschließende Projektablehnung unterdrückt auch die zulässige Budgetierungskante. Die Überprüfung der modellierten Architektur und die projektbezogene Freigabe erfolgen weiterhin im Projekt.

Die folgenden Prüfungen beziehen sich auf die vier Review-Anmerkungen zu PR #1677.

| Review-Thema | Änderung und Prüfnachweis |
|---|---|
| Lokale Bewertungen für exakte Paare | Gruppierte Tupelabfrage in begrenzten Batches. Die HSQL-Regression legt vier lokale Kombinationen an. Die Abfrage für die zwei veröffentlichten Paare liefert zwei Treffer und materialisiert keine Entscheidungs-Entities. |
| Jackson-3-Serialisierung | Der konfigurierte Mapper verwendet die gemeinsamen Annotationen aus `com.fasterxml.jackson.annotation`. Ein Test am Anwendungs-Mapper bestätigt, dass eine lokale Hypothese ohne Übersetzung das Feld `english` auslässt. |
| Deutsche Texte | Die Ladeprüfung wendet Inhalts- und Längenvorgaben auf beide Sprachen an. Tests decken leere und zu lange Begründungen und Bedingungen ab. |
| Herkunftsanzeige | Der Server gibt den Herkunftsbezeichner aus seiner Konstante an das Template weiter. Desktop- und Mobiltests benutzen einen abweichenden Testbezeichner und prüfen, dass die Oberfläche dem Serverwert folgt. |

Ein Index über beide Endpunkte und die Hypothesen-ID begrenzt die Arbeit bei wiederholten Zugriffen auf die betroffenen Kanten. Die Paketgröße ist von der Obergrenze für einzelne eingefrorene Vorschauen entkoppelt. Die auszuliefernde JSON-Datei ist 442.587 Bytes groß und belegt im Knowledge-JAR komprimiert 91.335 Bytes (89,2 KiB). Ihre SHA-256-Prüfsumme lautet `fd3fcb93fd3802158497790102b82f7bedce66a845c06a8b51739eeb1ef95a81`. Der Mikrobenchmark misst das Binden und die anschließende Endpunktauswahl nach der Erfassung der Arbeitsmappen, ohne Datenbank, Suchranking oder HTTP. Auf dem für diese Prüfung verwendeten HotSpot 25.0.5 mit zwei aktiven Prozessoren ergaben 31 neue Bindungen einen Median von 4,102 ms und ein 95. Perzentil von 4,954 ms. 10.001 warme Abfragen für `UA-1168` mit zwei Treffern lagen bei 2,263 µs im Median und 3,986 µs am 95. Perzentil. Dies sind lokale Messwerte für diesen Zugriffspfad.

#### Verhalten einer frischen Installation

Ein lokal gestartetes ausführbares Spring-Boot-Paket wurde mit leerer HSQLDB, aktivierten Feature-JARs, regulärer Anmeldung, abgeschalteten Embeddings und ohne generativen Endpunkt geprüft. Auf die Anforderung „Gehaltsabrechnung und Personalverwaltung: Gehälter, Abzüge und Leistungen für Beschäftigte berechnen.“ lieferte die Vorschau genau `UA-1604 USES CR-1036`. Belegtexte, deutsche und englische Erläuterungen und Bedingungen stimmten mit der Paketdatei überein. Über die reguläre API wurde daraus ein Projektvorschlag mit Status `PENDING`. Der Endpunkt für lokale Vorbereitungen meldete HTTP 204.

Beim Anwendungsfall Vorfallregistrierung erreicht die englische Beschreibung von Incident und Incident Record die Beziehung `UA-1269 PRODUCES IP-1821`. Auch die deutschen Formulierungen „Das Vorfallmanagement soll Vorfälle im IT-Service registrieren und ihren Verlauf dokumentieren“ und „Im Störungsmanagement soll für jede gemeldete Störung ein Vorfalldatensatz im IT-Servicemanagement angelegt werden“ lieferten diese Kante. Der erste Satz findet zunächst die Anwendung, der zweite das Informationsprodukt.

Bei „Gemeldete Dienstvorfälle registrieren und den gesamten Lebenszyklus jedes Vorfalls in einer eigenen Akte verfolgen“ blieb die Vorschau im ersten Paketlauf leer. Die unbeschränkte lexikalische Suche ordnete die Anwendung zwar auf Rang eins ihrer Wurzel ein, erreichte bei ihr aber nur 14,20 % gewichtete Wortabdeckung. Die Live-Vorschau hatte keinen qualifizierenden Treffer zum Starten der Beziehungssuche. Im bestehenden Suchvokabular bindet jetzt die deutsche Tätigkeitsphrase „Dienstvorfälle registrieren“ an Code und UUID der Anwendung. Der Änderung liegt dieselbe Katalogzeile zugrunde, die die Registrierung von Vorfällen in der Servicedomäne beschreibt. Im frisch gepackten und installierten Boot-JAR lieferte der ursprüngliche Satz fünf Hypothesen, darunter genau einmal die gesuchte Beziehung zur Vorfallsakte. Die Übernahme über die reguläre API lieferte HTTP 200 und einen Projektvorschlag mit Status `PENDING` samt zweisprachigem Beleg. Bei Beschränkung auf Informationsprodukte, bei einer reinen Glossarerwähnung und bei einer Akte mit Datumsfeld ohne Dienststörung blieb die Vorschau jeweils leer. Der Gehaltsabrechnungsfall lieferte weiterhin genau seinen einen Treffer. Die Prüfung erfolgte mit der regulären Suchschwelle und Kandidatenplanung.

### Lokal reproduzieren

Im angewendeten Checkout mit JDK 25 ausführen. Der Maven Wrapper kann bei gefülltem lokalen Artefaktcache mit `-o` arbeiten.

```bash
./mvnw -pl taxonomy-knowledge -am \
  -Dtest=BundledCatalogueCoverageAudit,BundledCatalogueRelationsTest,CatalogueRelationPreparationStoreTest,CataloguePreviewRelationIndexTest,PreparedCatalogueProposalImportTest,CatalogueSearchVocabularyTest \
  -Dsurefire.failIfNoSpecifiedTests=false test

./mvnw -pl taxonomy-app -am -Dtest=BundledCataloguePreviewTest \
  -Dsurefire.failIfNoSpecifiedTests=false test

./mvnw -pl taxonomy-knowledge -am -Dtest=BundledCatalogueRelationsBenchmark \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Unter `taxonomy-knowledge/target/catalogue-coverage/` enthält `summary.txt` die Zähler. `pairs.tsv` führt die Einzelpaare mit ihren Rängen, Feldindikatoren, zulässigen gerichteten Beziehungstypen, beiden Fundstellen und redaktionellem Status auf. `literal-references.tsv` enthält die Originaltextumgebung zu den 392 wörtlichen Treffern. Alle drei Ausgaben entstehen ausschließlich beim Audit. Die Hypothesen liegen im Knowledge-JAR unter `data/prepared-catalogue-relations-v1.json`. Auch das Knowledge-JAR im ausführbaren Spring-Boot-Paket enthielt bei der Prüfung dieselbe JSON-Datei bytegenau.

Die lokale QA umfasste 30 gezielte Java-Regressionen, sechs zusätzliche Regressionstests zum Suchvokabular, den Coverage-Audit, den genannten Mikrobenchmark, den Spring-Boot-/MockMvc-Test sowie vier PDF-Evidenztests und sechs Chromium-Fälle. Ein separater Anlauf zum Kompilieren aller 865 Testquellen des App-Moduls wurde vom Host beendet. Der gezielte Integrationstest lief auf dem endgültigen Datenstand. Der 20-Modul-Paketbau mit vorkompilierten Klassen war erfolgreich. Ein vollständiger Durchlauf der gesamten Repository-Testsuite ist offen.
