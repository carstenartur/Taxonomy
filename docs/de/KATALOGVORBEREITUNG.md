# Katalogbeziehungen vor der Auslieferung vorbereiten

Eine Standardinstallation zeigt in der Live-Vorschau bereits gerichtete Vorschläge aus der mitgelieferten Katalogausgabe. Dafür genügen die lokale Suche und das installierte Wissensmodul. Pro Vorschlag stehen die beiden C3-Elemente, die Belege aus ihren Beschreibungen, eine Begründung und die Anwendungsbedingungen zur Verfügung. Bei einem Beleg aus einem Prozesshandbuch lässt sich die genannte Ausgabe direkt an ihrer Quellenangabe erkennen. Kapitel und Seiten stehen neben dem Link zur Veröffentlichung.

## Ein konkreter Fall

Unter „Analyse“ die Geschäftsprozesse und Informationsprodukte wählen und die Live-Vorschau aktivieren. Als Anforderung beispielsweise eingeben:

> Das Kundenbeziehungsmanagement verwendet den aktuellen IT-Servicekatalog und bestehende Dienstgütevereinbarungen.

Beim Prozess **BP-1246** sind der **IT-Servicekatalog (IP-1472)** und die **Dienstgütevereinbarung (IP-1884)** mögliche Eingaben. FitSM-2 v3.0.2, PR7, nennt beide ausdrücklich. Eine vorgeschlagene Kante hat die Richtung vom Prozess zum konsumierten Informationsprodukt und den Typ `CONSUMES`. In der Detailansicht die Anwendungsbedingungen mit dem konkreten Anforderungstext abgleichen. Eine Übernahme legt einen Projektvorschlag mit ausstehender Entscheidung an.

## Abdeckung lesen

Unter „Administration“ den Abschnitt „Katalogbeziehungen vorbereiten“ öffnen. Er zeigt die Abdeckung der gebundenen Auslieferung getrennt vom lokalen Prüfstand. Der herunterladbare Quellenindex enthält die Prozesszeilen, die vorhandenen Quellenhinweise, die Zuordnungen zum untersuchten NISP-Modell und die Ausgaben, gegen die geprüft wurde.

Ein erfasster Prozess wurde beim Erstellen des Index gelesen. Ein Quellenhinweis stammt aus einer Zelle der Arbeitsmappe. Bei einer **extern belegten Beziehung** stützt eine identifizierte Stelle der angegebenen Ausgabe die redaktionelle Ableitung. Eine identische NISP-UUID ordnet dasselbe Element im externen Modell zu. Aussagen über die Anwendbarkeit im konkreten Projekt erfordern dessen Anforderungstext.

### Geprüfter Auslieferungsstand

Für die C3-Arbeitsmappe vom 25. August 2025 enthält der Stand 479 gerichtete Hypothesen. 86 davon haben mindestens eine externe Belegstelle. Dabei sind 39 verschiedene C3-Geschäftsprozesse vertreten. Für alle 86 Ein- und Ausgabeaussagen der 14 FitSM-Prozesse liegt eine redaktionelle Begründung auf Deutsch und Englisch vor. 17 Aussagen haben eine vollständige Zuordnung zu einem gerichteten C3-Paar, 29 sind teilweise zugeordnet. Bei 40 Aussagen ist eine Zuordnung weiterhin offen.

Im zweisprachigen Standardplan mit allen Wurzeln und sechs lexikalischen Kandidaten je zulässigem Ausgangselement sind 286 der 8.958 gerichteten Paare als Vorschlag mitgeliefert. Weitere 369 Paare wurden bereits anhand beider Katalogtexte redaktionell geprüft und als unzureichend belegt zurückgestellt. Bei einer neuen lokalen GUI-Vorbereitung bleiben mit den Standardeinstellungen 8.303 Paare zur Prüfung. Die Planung selbst benötigt keine Modellanfrage. Beide Sprachfassungen bringen ihre geprüften Ranglisten mit. Bei abweichenden Eingaben oder Sucheinstellungen berechnet die Anwendung die Kandidaten erneut.

## Eigene Bewertungen

Ein lokaler Modelllauf dient weiteren oder geänderten Katalogbeziehungen. Mit „Bereits redaktionell geprüfte Paare ebenfalls lokal prüfen“ nimmt eine neue Vorbereitung auch Paketvorschläge und bisher unzureichend belegte Paare auf. Fortsetzen verwendet den gespeicherten Arbeitsvorrat. Ein Budget von zehn bezeichnet bis zu zehn logische Modellanfragen in diesem Durchlauf. Das redaktionelle Prüfprotokoll lässt sich unter „Katalogbeziehungen vorbereiten“ herunterladen. Eine Projektablehnung oder eine kompatible lokale Entscheidung gilt weiterhin.

Der Auslieferungsindex wird für passende Standardquellen angezeigt. Für eigene Arbeitsmappen oder abweichende Metamodelle zeigt die Oberfläche an, wenn kein passender Index vorliegt.
