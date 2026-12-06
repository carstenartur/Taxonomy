# BSI-Kriterienkatalog-Checkliste für KI-Modelle

Diese Arbeitsunterlage verknüpft Prüffragen zur KI-Nutzung mit Taxonomy-Funktionen. Halten Sie für jeden Prüfpunkt installierten Stand, Konfiguration, Stichprobe, Ergebnis und verantwortliche Person fest. Ein ausgefüllter Prüfbogen gilt nur für den untersuchten Einsatz.

---

## Inhaltsverzeichnis

1. [Modellwahl und Herkunft](#modellwahl-und-herkunft)
2. [Integrationskontrolle](#integrationskontrolle)
3. [Logging und Nachvollziehbarkeit](#logging-und-nachvollziehbarkeit)
4. [Datensouveränität](#datensouveränität)
5. [Robustheit und Ausfallsicherheit](#robustheit-und-ausfallsicherheit)
6. [Transparenz und Erklärbarkeit](#transparenz-und-erklärbarkeit)
7. [Menschliche Aufsicht](#menschliche-aufsicht)
8. [Prompt-Injection-Schutz](#prompt-injection-schutz)
9. [SBOM und Lieferkette](#sbom-und-lieferkette)
10. [Schutz vor Bias](#schutz-vor-bias)
11. [Regelmäßige Überprüfung](#regelmäßige-überprüfung)
12. [Zusammenfassung](#zusammenfassung)

---

## Modellwahl und Herkunft

Erfassen Sie Produktversion, aktivierten Anbieter, Endpunkt und bereitgestelltes Modell. Unter **Hilfe → Über diese Anwendung** zeigt Taxonomy beim geladenen lokalen Encoder Modell- und Tokenizer-Prüfsummen. Ein konfigurierter Modellname allein identifiziert die tatsächlich ausgelieferten Gewichte eines entfernten Dienstes nicht. [Anbieter](AI_PROVIDERS.md) · [KI-Transparenz](AI_TRANSPARENCY.md)

## Integrationskontrolle

Prüfen Sie die Berechtigungen für Promptvorlagen, die Anbieterauswahl und die für die Installation gesetzten Größen- und Aufrufgrenzen. Dokumentieren Sie den wirksamen Wert und das Verhalten bei einer Überschreitung. [Konfiguration](CONFIGURATION_REFERENCE.md)

## Logging und Nachvollziehbarkeit

Für den ausgewählten Lauf können Anbieter, Originalantworten, Dauer und Fehler verfügbar sein. Ein Projektsnapshot bindet Bewertungen und Belege an eine Anforderungsversion. Sicherheitsevents und Modell-Checkpoints haben eigene Protokolle. Prüfen Sie Einsichtsrechte, aktivierte Protokollierung und Aufbewahrung am Zielsystem. [Entscheidungsbericht](DECISION_RATIONALE_REPORT.md) · [Sicherheit](SECURITY.md)

## Datensouveränität

Ein vorgeladenes ONNX-Modell ermöglicht lokale Embedding-Inferenz. Für generative Arbeit kann ein eigener OpenAI-kompatibler Server konfiguriert werden. Prüfen Sie für alle aktiven Dienste Netzpfade, Verarbeitungsorte, Aufbewahrung und Datenklassen. Die Daten in einem Prompt hängen vom eingegebenen Inhalt ab. [KI-Anbieter](AI_PROVIDERS.md) · [Datenschutz](DATA_PROTECTION.md)

## Robustheit und Ausfallsicherheit

Erproben Sie mit dem vorgesehenen Modell Normalbetrieb, fehlende Antworten und eine Unterbrechung. Prüfen Sie, ob offene Arbeit sichtbar bleibt und welche gespeicherten Antworten bei einer zulässigen Fortsetzung wiederverwendet werden. [Job-Center](PROJECT_REQUIREMENT_PORTFOLIO.md#portfolio-journal-recovery)

## Transparenz und Erklärbarkeit

Prüfen Sie einen positiven Wert, eine begründete Null, eine übersprungene Frage und eine offene Beziehung am selben Beispiel. Nicht jeder Katalogknoten erhält eine eigenständige Bewertung. Modellqualität und Vollständigkeit brauchen unabhängige fachliche Prüfkriterien. [Bewertungsregeln](TAXONOMY_SCORING.md) · [Referenzprüfung](../testing/reference-architecture-playbook.md)

## Menschliche Aufsicht

Ein gestarteter Auftrag kann Antworten selbstständig speichern. Prüfen Sie gesondert, wer eine Anforderungsversion übernehmen, einen Beziehungsvorschlag bestätigen und einen Modellstand veröffentlichen darf. [Projektportfolio](PROJECT_REQUIREMENT_PORTFOLIO.md) · [Architektureditor](ARCHITECTURE_EDITOR.md)

## Prompt-Injection-Schutz

Größenbegrenzte Eingaben, verwaltete Vorlagen und die Validierung strukturierter Antworten begrenzen einzelne Eingaben und Verarbeitungsschritte. Prüfen Sie das eingesetzte Modell auch mit fachfremden Anweisungen im Testdokument und kontrollieren Sie, welche Inhalte als Beleg in das Ergebnis gelangen. [KI-Transparenz](AI_TRANSPARENCY.md)

## SBOM und Lieferkette

Prüfen Sie die CycloneDX-Stückliste für das tatsächlich ausgelieferte Build sowie die Herkunft der zusätzlich installierten Modelle und Erweiterungen. Taxonomys MIT-Lizenz und die Lizenznachweise der Abhängigkeiten sind getrennt ausgewiesen. [Lizenz](../../LICENSE) · [Drittanbieterhinweise](../../THIRD-PARTY-NOTICES.md)

## Schutz vor Bias

Vergleichen Sie Modellantworten an vorab festgelegten Fachfällen einschließlich schwieriger, mehrdeutiger und mehrsprachiger Beispiele. Embedding-Suche und Textgenerierung haben unterschiedliche Bewertungsmaßstäbe. Benennen Sie offene Fälle und die verantwortliche Prüfstelle. [Beobachtete Abrufqualität des lokalen Modells](../testing/local-onnx-multilingual-retrieval.md)

## Regelmäßige Überprüfung

Folgende Intervalle sind ein Vorschlag für den Betrieb.

| Intervall | Aktivität | Verantwortlich |
|---|---|---|
| **Monatlich** | SBOM-Prüfung auf bekannte Schwachstellen | IT-Sicherheitsbeauftragter |
| **Quartalsweise** | Provider-Vergleich und Bias-Stichprobe | Fachverantwortlicher KI |
| **Halbjährlich** | Überprüfung der BSI-Checkliste gegen aktuelle BSI-Richtlinien | IT-Sicherheitsbeauftragter |
| **Jährlich** | Vollständiges KI-Audit inkl. Risikoklassifizierung | Datenschutzbeauftragter + IT-Sicherheit |

## Zusammenfassung

Dokumentieren Sie offene Punkte, Nachweise, Zuständigkeit und Termin je Einzelfall. Eine Gesamtbewertung erfordert die Ergebnisse der Prüfungen am eingesetzten System.

## Verwandte Dokumentation

- [AI Transparency](AI_TRANSPARENCY.md) — KI-Transparenz und Datenflüsse
- [AI Providers](AI_PROVIDERS.md) — LLM-Provider-Konfiguration
- [Security](SECURITY.md) — Sicherheitsarchitektur
- [Data Protection](DATA_PROTECTION.md) — Datenschutz und DSGVO
- [Deployment Checklist](DEPLOYMENT_CHECKLIST.md) — Deployment-Checkliste für Behördenumgebungen
- [AI Literacy Concept](AI_LITERACY_CONCEPT.md) — Schulungskonzept gemäß EU AI Act Art. 4
