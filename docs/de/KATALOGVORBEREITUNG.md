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

Für die C3-Arbeitsmappe vom 25. August 2025 enthält der Stand 374 gerichtete Hypothesen. 15 davon ziehen eine externe Belegstelle heran. Das betrifft sieben verschiedene C3-Prozesse. Der FitSM-Bericht enthält 41 Eingaben und 45 Ergebnisse aus allen 14 Prozessen der betrachteten Ausgabe. Für sechs Eingaben und sechs Ergebnisse ist eine typisierte C3-Zuordnung hinterlegt. Bei 74 Aussagen ist sie offen. Die Aussagen an weiteren Prozessschnittstellen erscheinen als Fundstelle ihrer jeweiligen Beziehung.

Im zweisprachigen Standardplan mit allen Wurzeln, sechs Kandidaten je Ausgangselement und lexikalischer Suche sind 255 der 8.958 gerichteten Paare bereits mitgeliefert. Für die zusätzliche lokale Prüfung ergeben sich unter diesen Einstellungen 8.703 Paare. Das Anlegen der Liste verbraucht keine logische Modellanfrage.

## Eigene Bewertungen

Ein lokaler Modelllauf dient zusätzlichen oder geänderten Katalogbeziehungen. Neue Läufe aus der GUI sparen bereits mitgelieferte gerichtete Paare standardmäßig aus. „Bereits mitgelieferte Paare ebenfalls lokal prüfen“ schaltet ihre erneute Bewertung frei. Fortsetzen verwendet den gespeicherten Arbeitsvorrat. Ein Budget von zehn bezeichnet bis zu zehn logische Modellanfragen in diesem Durchlauf. Eine kompatible lokale Entscheidung hat bei der Vorschau Vorrang. Katalogumfang, Projektablehnungen und das ausgewählte Architekturprofil gelten auch für Vorschläge aus Fachquellen.

Der Auslieferungsindex wird für passende Standardquellen angezeigt. Für eigene Arbeitsmappen oder abweichende Metamodelle zeigt die Oberfläche an, wenn kein passender Index vorliegt.
