# Verwaltungsquellen für Anforderungen

Taxonomy kann Verwaltungsquellen zu einer Anforderung heranziehen. Ein Treffer zeigt, welcher externe Eintrag für den Text in Betracht kommt. Für vorgeschlagene C3-Elemente und Modellbeziehungen braucht es weiterhin eigene Belege.

## Beziehungen im veröffentlichten Referenzmodell nachschlagen

Wählen Sie in der Analyse unter **Verwaltungsquellen** die Ausgabe **Referenzmodelle mit Beziehungen · bundled-2**. Geben Sie etwa „Die Behörde muss den Bescheid zustellen“ ein. Öffnen Sie in der Vorschau die FITKO-Fundstelle und darin **Veröffentlichtes Referenzmodell**. Zu jeder Beziehung sehen Sie Typ, Ausgangs- und Zielelement sowie die ursprünglichen Kennungen. Ein weiterer Einstieg ist „Vorgangsregistrierung“ für das niederländische Kommunalmodell GEMMA. Die Quellen gelten in ihrem jeweiligen Verwaltungsraum.

Mit einer privat bezogenen Originaldatei von EIRA 7.0.0 können berechtigte Nutzer im selben Dialog eine EU-Modellsicht für ihren Arbeitsbereich importieren. Ein neuer Importstand verbindet die bisherigen privaten Einträge mit den Referenzmodellen aus `bundled-2`. Ältere Importstände behalten ihre damalige Katalogausgabe. Die Modellbeziehungen bleiben beim späteren Öffnen oder Exportieren des Entscheidungsberichts an den gespeicherten Analysestand gebunden. Im Modellierungsprofil ADMBw entscheidet weiterhin dessen Beziehungskatalog über jede konkrete Projektkante. [Umfang, Originalquellen und Reproduktion](../features/PUBLIC_REFERENCE_MODELS.md)

## Verwendung in einer Unternehmensarchitektur

| Veröffentlichte Beziehung | Übertragbare Architekturfrage | Beispiel in einem Unternehmen |
| --- | --- | --- |
| FITKO modelliert einen Informationsfluss vom Onlinedienst des Antragstellers zum Fachverfahren der zuständigen Stelle. | Welche Anwendung übergibt den Eingang an das bearbeitende System? | Ein Kundenportal übergibt eine Reklamation an die Fallbearbeitung. |
| GEMMA modelliert, dass eine Komponente zur Vorgangsregistrierung die Zaken API umfasst und dass diese Schnittstelle den zugehörigen API-Standard realisiert. | Welche Komponente stellt die Schnittstelle bereit und welche Spezifikation erfüllt sie? | Eine Fallmanagement-Anwendung übernimmt die Verantwortung für ihre Vorgangsschnittstelle. |

Die Unternehmensbeispiele sind mögliche Übertragungen. Für den eigenen Entwurf sind die tatsächlich beteiligten Systeme, ihre Verantwortlichen und die verlangten Übergaben zu ermitteln. Für die vorgelagerte Frage, **welche Geschäftsprozesse** in mehreren Branchen wiederkehren, veröffentlicht APQC das *Cross-Industry Process Classification Framework*. Es dient hier als ergänzende Lesequelle. [FITKO-Originalmodell](https://docs.fitko.de/fit/fit-referenz/dokumentation_refarc/inanspruchnahme/archimate_inanspruchnahme/) · [GEMMA-Modellexporte](https://www.gemmaonline.nl/wiki/DisplayArchiMateExports) · [APQC PCF 8.0](https://www.apqc.org/resource-library/resource-listing/apqc-process-classification-framework-pcf-cross-industry-pdf-13)

## FIM-Leistungskatalog-Import

1. Öffnen Sie in der Analyse die **Verwaltungsquellen**. Anfänglich ist die Auswahl ausgeschaltet. In der mitgelieferten Ausgabe können Sie nach Verwaltungsebene, Schema und Art blättern. Die Sammlung enthält kommunale, Landes-, Bundes- und EU-Beispiele.
2. Wählen Sie für eine eigene FIM-Ausgabe einen beschreibbaren privaten Arbeitsbereich und Branch. Wer als Architekt die Importberechtigung hat, kann FIM-Portal-JSON für Leistungssteckbriefe, Prozesse oder Baukastenfelder hochladen. Unterstützt sind Einzelobjekte und Seiten mit einer Liste unter `items`. Der Import speichert den SHA-256-Wert der hochgeladenen Bytes und liefert eine unveränderliche Revision.
3. Wählen Sie diese Ausgabe für Vorschau oder Analyse. Bei einem Treffer können Sie Kennung, Fassung, Zuständigkeiten und Quellenlink prüfen. Weitere Importe ergänzen den Bestand dieses Arbeitsbereichs. Frühere Revisionen bleiben abrufbar.
4. Öffnen Sie im Projekt die gespeicherte Analyse und exportieren Sie den Entscheidungsbericht. HTML und Word enthalten die Verwaltungsquellen als eigenen Abschnitt. JSON, CSV und XLSX weisen die gewählte Ausgabe und ihre Treffer aus, auch bei null Treffern. Die Anlage einer Anforderung und der Start einer Analyse sind eigene Bedienschritte.

Pro Datei gelten 2 MiB, pro Seite 200 Einträge und pro Arbeitsbereich 1.000 verschiedene Datensätze als Obergrenzen. Der Abgleich läuft lokal gegen die gewählte Quellenausgabe. Die [technische Anleitung](../features/ADMINISTRATIVE_SOURCES.md) enthält unterstützte FIM-Formate, Berechtigungen, REST-Pfade und Beispieldateien.

## Verwaltungsvorschriften-Parser

Für eine Vorschrift oder Spezifikation als PDF oder DOCX öffnen Sie den **Dokumentenimport**. Die regelbasierte Extraktion bietet Textstellen zur Auswahl an. Für die optionale generative Extraktion und Zuordnung wird der konfigurierte Modellanbieter verwendet. Beim Projektimport lassen sich angenommene Anforderungen mit Dokumentversion und Quellfragmenten speichern. [Dokumentenimport und Herkunft](DOCUMENT_IMPORT.md) · [Ablauf im Projekt](PROJECT_REQUIREMENT_PORTFOLIO.md#portfolio-import)

## 115-Wissensbasis-Anbindung

Ein Konnektor zur Abfrage oder Synchronisation der 115-Wissensbasis ist als Erweiterung vorgesehen. Volltext-, semantische und Hybridsuche greifen auf die jeweils eingerichteten Indizes zu.

## XÖV-Schema-Mapping

Die automatische Abbildung von XÖV-Nachrichtenschemata auf Architekturelemente ist als Erweiterung vorgesehen. Der verfügbare FIM-JSON-Import erschließt Metadaten zu Verwaltungsquellen. [Importprofile für Frameworks](FRAMEWORK_IMPORT.md)

Im eigenen Entwurf können fachlich passende Bausteine auf bevorzugte Anwendungen oder Dienste der Zielorganisation verweisen. [Organisationsbezogene Bausteinauswahl im Architekturauftrag](ORGANISATIONSBEZOGENE_BAUSTEINE.md)
