# UA – User Applications: Gruppierung und Bewertung

[Gemeinsamer Bewertungsvertrag und verbindliche Quellgrenzen](../TAXONOMY_SCORING.md) · [English](../../en/taxonomies/UA.md)

## Gegenstand und geschützte Hierarchie

Der UA-Prompt betrachtet benutzerseitige Werkzeuge, operative Anwendungen und Bedienoberflächen. Der Baum folgt dem Quellkatalog. Eine Anwendungsart ist nicht automatisch ein Herstellerprodukt, eine eingesetzte Instanz oder ein Informationsprodukt. Der Metadatentyp `PRODUCT`, nicht der alltägliche Begriff Softwareprodukt, entscheidet über den gesonderten IP-Bewertungsweg.

**Der aktuelle Auftrag ordnet UA nicht neu.** Originaleinträge, Beschreibungen, IDs, Quellstatus, Elternbeziehungen und Reihenfolge bleiben erhalten. Erlaubte Navigationszusätze betreffen ausschließlich belegte IP-Anschlusslücken. Eine Mehrfachhierarchie ist nicht gefordert; das frühere E-Mail-Client-Beispiel war eine mögliche Ordnungsdiskussion, kein Auftrag zur Einführung zusätzlicher UA-Facetten.

## Bewertung heute

UA-Kategorien verwenden die gemeinsame Elternbudgetverteilung. Kommunikations- und Auswertungsfunktionen können zum Beispiel Anteile 40 und 20 eines Elternwerts 60 erzeugen. Diese Zahlen sind Gewichte, keine Anzahl erforderlicher Programme und kein Beleg für zwei getrennte Anwendungen. Eigene und anwendbare Quell-Vorfahrenbeschreibungen bleiben erhalten. Auch kleine positive Anteile bleiben als Dezimalwerte erhalten.

## Klassifikation und konkreter Beitrag

Ein Client kann E-Mail und Terminverwaltung anbieten. Für eine Anforderung wird sein konkret benötigter Beitrag betrachtet; E-Mail-Eignung fordert nicht sämtliche anderen Funktionen. Zusätzliche Funktionen oder eine andere Betriebsform rechtfertigen keine Änderung seiner offiziellen Katalogposition. Ein zusätzlich benötigtes Planungswerkzeug und ein alternativer E-Mail-Client sind unterschiedliche Bedarfssituationen, die ähnliche Scores nicht unterscheiden.

Unterschiedliche tatsächliche Anwendungsinstanzen bleiben trotz gleicher Klassifikation verschieden. Eine aus der Anforderung abgeleitete Beziehung zwischen Originalbegriffen ist als eigene Analyseaussage gekennzeichnet, nicht als offizielle Herausgeberaussage. Lokale IP-Navigationshilfen dürfen weder Quelle noch Ziel einer solchen Architekturbeziehung werden. Die zentrale Laufzeitdurchsetzung dieser Grenze bleibt offen.

## Abnahme

UA-Quellhierarchie und Reihenfolge bleiben unverändert. Unterschiedliche Anforderungsbeiträge behalten Begründungen; mehrere nötige Anwendungen bleiben möglich; Alternativen werden nicht ohne Entscheidung gemeinsam übernommen. Lokale Hilfsknoten werden weder als offizielle Klassifikationen noch als Architektur-Endpunkte eingesetzt. Der gemeinsame Bewertungsvertrag benennt die noch offene Scoremigration.

## Implementierungsquellen

[UA-Prompt](../../../taxonomy-analysis/src/main/resources/prompts/UA.txt) · [Kategorie-/Produktauswahl](../../../taxonomy-analysis/src/main/java/com/taxonomy/analysis/service/LlmService.java) · [Katalogmodell](../../../taxonomy-knowledge/src/main/java/com/taxonomy/catalog/model/TaxonomyNode.java)
