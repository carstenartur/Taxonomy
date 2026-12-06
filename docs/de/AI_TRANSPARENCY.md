# KI-Transparenz

Dieses Dokument beschreibt die KI-Funktionen, ihre Datenflüsse und die verfügbaren Nachweise für Architekturarbeit in Behörden und Unternehmen.

---

## Inhaltsverzeichnis

1. [Klassifizierung des KI-Systems](#klassifizierung-des-ki-systems)
2. [Übersicht der KI-Komponenten](#übersicht-der-ki-komponenten)
3. [Unterstützte LLM-Anbieter](#unterstützte-llm-anbieter)
4. [Datenflüsse](#datenflüsse)
5. [Bewertung und Erklärbarkeit](#bewertung-und-erklärbarkeit)
6. [Lokales Embedding-Modell](#lokales-embedding-modell)
7. [Menschliche Aufsicht](#menschliche-aufsicht)
8. [Einschränkungen und Risiken](#einschränkungen-und-risiken)
9. [Diagnose und Überwachung](#diagnose-und-überwachung)
10. [Konfiguration für den behördlichen Einsatz](#konfiguration-für-den-behördlichen-einsatz)
11. [Unterlagen zur Bewertung des KI-Einsatzes](#zeitplan-zur-einhaltung-der-ki-verordnung)
12. [Unterlagen für eine BSI-orientierte Prüfung](#bsi-konformität)

---

## Klassifizierung des KI-Systems

Der vorgesehene Produktzweck und die Datenflüsse bilden einen Ausgangspunkt für die Bewertung des konkreten Einsatzes.

| Aspekt | Bewertung |
|---|---|
| **Einsatzkontext** | Fachliche Entscheidungshilfe für Architektur und Anforderungsanalyse. Zweck, Daten, Modellbetrieb und Auswirkungen des konkreten Vorhabens sind bei der Einführung zu bewerten. |
| **Zweck** | Entscheidungsunterstützungswerkzeug für IT-Architekten. Alle KI-Ausgaben sind beratend und erfordern eine menschliche Überprüfung. |
| **Automatisierung** | Nach dem Start kann Taxonomy Fragen stellen, gültige Antworten speichern und Vorschläge ableiten. Die Übernahme in die Anforderung oder die Arbeitsarchitektur erfolgt durch die jeweils vorgesehene Prüfentscheidung. |
| **Datenumfang** | Anforderungstexte, Dokumentauszüge, gespeicherte Modellbelege und Benutzerdaten können je nach Inhalt personenbezogene Angaben enthalten. Der gewählte Anbieter bestimmt, wo die ihm übermittelten Texte verarbeitet werden. |

---

## Übersicht der KI-Komponenten

Taxonomy verwendet generative Modelle und lokale Embeddings für unterschiedliche Arbeitsschritte.

### 1. LLM-basierte Analyse (Cloud oder lokal)

| Aspekt | Detail |
|---|---|
| **Zweck** | Bewertung von Taxonomie-Knoten (0–100) anhand einer Geschäftsanforderung |
| **Eingabe** | Text der Geschäftsanforderung + Beschreibungen der Taxonomie-Knoten |
| **Ausgabe** | Relevanzwerte, Begründungstexte, Architekturempfehlungen |
| **Modelle** | Siehe [Unterstützte LLM-Anbieter](#unterstützte-llm-anbieter) |
| **Menschliche Überprüfung** | Erforderlich — Bewertungen werden zur Überprüfung angezeigt, nicht automatisch angewendet |

### 2. Lokales Embedding-Modell (On-Premises)

| Aspekt | Detail |
|---|---|
| **Zweck** | Semantische Suche über Taxonomie- und Architekturelemente |
| **Eingabe** | Suchanfragen und Beschreibungen der Taxonomie-Knoten |
| **Ausgabe** | Vektoreinbettungen für die Ähnlichkeitsrangfolge |
| **Modell** | sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2 (384 Dimensionen, ONNX Runtime) |
| **Datenspeicherort** | Vollständig lokal — keine externen API-Aufrufe |

### 3. KI im Dokumentenimport

Die Dokumentenimport-Funktion bietet neben der regelbasierten Extraktion zwei
KI-gestützte Modi:

| Modus | Prompt-Code | Zweck | An LLM gesendete Daten |
|-------|-------------|-------|------------------------|
| **KI-gestützte Extraktion** | `extract-default` / `extract-regulation` | Umsetzbare Anforderungen aus Dokumenttext extrahieren | Dokumenttext (auf 15.000 Zeichen gekürzt) |
| **Direktes Architektur-Mapping** | `reg-map-default` | Regulierungstext auf Taxonomie-Knoten abbilden | Dokumenttext + vollständige Taxonomie-Knotenliste |

**Hinweise zur Datensensitivität:**

- Dokumenttext wird an den konfigurierten LLM-Anbieter gesendet (Cloud oder lokal)
- Die vollständige Taxonomie-Knotenliste (Code + Name, ca. 2.500 Knoten) ist in
  Regulation-Mapping-Prompts enthalten
- Es sollten keine personenbezogenen Daten in hochgeladenen Dokumenten enthalten sein
- Alle KI-Ausgaben werden zur menschlichen Überprüfung präsentiert
- Prompts sind über das Admin-Panel anpassbar (siehe [Dokumentenimport](DOCUMENT_IMPORT.md))

---

<a id="supported-llm-providers"></a>
## Unterstützte LLM-Anbieter

Zur Grundausstattung gehören Gemini, OpenAI, DeepSeek, Qwen, Llama und Mistral sowie zwei weitere Ausführungsarten. Mit `CUSTOM_OPENAI` sendet Taxonomy generative Anfragen an einen konfigurierten OpenAI-kompatiblen Chat-Completions-Endpunkt, etwa einen selbst betriebenen vLLM-Server. `LOCAL_ONNX` berechnet Embeddings im Anwendungsprozess für Suche und Ähnlichkeitsbewertung. Generative Beziehungsprüfung und Neuformulierung brauchen einen sprachgenerierenden Anbieter. Installierte Erweiterungen können zusätzliche Anbieter registrieren.

### Anbieterauswahl

Eine zulässige Auswahl für den einzelnen Lauf hat Vorrang vor `LLM_PROVIDER`. Ohne Vorgabe prüft Taxonomy die konfigurierten Cloud-Schlüssel in der Reihenfolge Gemini, OpenAI, DeepSeek, Qwen, Llama und Mistral und anschließend URL und Modell für `CUSTOM_OPENAI`. Fehlt jede Konfiguration, ist Gemini vorausgewählt. Für eine Anfrage muss der Anbieter betriebsbereit sein. Eingebaute Modellvorgaben, eigene Endpunkte und Betriebsprüfung beschreibt die [Anbieterreferenz](AI_PROVIDERS.md).


---

## Datenflüsse

### Cloud-LLM-Analyse (Gemini, OpenAI usw.)

```
┌─────────────┐     Business requirement text     ┌──────────────┐
│  User        │ ──────────────────────────────────▶│  Application  │
│  (Browser)   │                                    │  Server       │
└─────────────┘                                    └──────┬───────┘
                                                          │
                           Prompt (requirement + taxonomy  │
                           node names/descriptions)        │
                                                          ▼
                                                   ┌──────────────┐
                                                   │  LLM Provider │
                                                   │  (Cloud API)  │
                                                   └──────┬───────┘
                                                          │
                           Scored response (JSON with      │
                           scores and justifications)      │
                                                          ▼
┌─────────────┐     Scored taxonomy tree            ┌──────────────┐
│  User        │ ◀──────────────────────────────────│  Application  │
│  (Browser)   │                                    │  Server       │
└─────────────┘                                    └──────────────┘
```

**An den LLM-Anbieter gesendete Daten:**

- Text der Geschäftsanforderung (vom Benutzer bereitgestellt)
- Namen und Beschreibungen der Taxonomie-Knoten (aus dem C3-Katalog)
- Prompt-Vorlage (Systemanweisungen)

**NICHT gesendete Daten:**

- Benutzeranmeldedaten oder Kontoinformationen
- IP-Adressen oder Sitzungsdaten
- Frühere Analyseergebnisse (sofern nicht ausdrücklich im Prompt enthalten)

### Lokale Analyse (LOCAL_ONNX)

```
┌─────────────┐     Business requirement text     ┌──────────────┐
│  User        │ ──────────────────────────────────▶│  Application  │
│  (Browser)   │                                    │  Server       │
└─────────────┘                                    │  (local ONNX  │
                                                   │   inference)   │
                                                   └──────┬───────┘
                                                          │
┌─────────────┐     Scored taxonomy tree            │
│  User        │ ◀──────────────────────────────────┘
│  (Browser)   │
└─────────────┘
```

**Keine externe Datenübertragung.** Die gesamte Verarbeitung findet innerhalb der Anwendungs-JVM statt.

---

<a id="scoring-and-explainability"></a>
## Bewertung und Erklärbarkeit

### Wie Bewertungen generiert werden

Die hierarchische Analyse bewertet jede ausgewählte Wurzel unabhängig. Ein positiver Wert eröffnet ein Budget für ihre Unterkategorien. Ein begründeter Ausschluss schließt den Zweig. Fehlt eine entscheidende Angabe, kann die Wurzel mit einer Rückfrage offen bleiben. Konkrete Katalogprodukte erhalten eine eigene Eignungsbewertung. Die lokale Vorschau und die begrenzte Kandidatenprüfung haben eigene Ergebnisse. [Berechnung und Grenzen](TAXONOMY_SCORING.md)

### Erklärungsnachweise

Gespeicherte Bewertungen können Begründungen und Belegstellen zur Anforderung enthalten. Die vollständige Analyse prüft gesondert mögliche gerichtete Beziehungen. Der resultierende Graph kann leer sein, auch wenn alle vorgesehenen Suchaufgaben erledigt sind. Die Quellen, den Suchumfang und die offenen Fragen zeigt der [Entscheidungsbericht](DECISION_RATIONALE_REPORT.md).

### Einschränkungen der Erklärbarkeit

- LLM-Begründungen werden vom Modell generiert und spiegeln möglicherweise nicht exakt die interne Bewertungslogik wider
- Verschiedene Anbieter können dieselbe Anforderung unterschiedlich bewerten
- Bewertungen sollten als **beratende Vorschläge** interpretiert werden, nicht als definitive Einschätzungen
- Bei `LOCAL_ONNX` stammt der Wert aus der Ähnlichkeit der Embeddings. Das Modell erzeugt keine sprachliche Begründung.

---

## Lokales Embedding-Modell

| Aspekt | Detail |
|---|---|
| **Modell** | sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2 |
| **Architektur / Profil** | Mehrsprachiger MiniLM-Transformer / `MULTILINGUAL_MINILM_L12` |
| **Dimensionen** | 384 |
| **Laufzeitumgebung** | ONNX Runtime via DJL (Deep Java Library) |
| **Download** | Standardmäßig deaktiviert; geprüfte Vorabbereitstellung empfohlen. Laufzeitdownloads erfordern aktivierte Embeddings und ausdrückliche Freigabe. |
| **Größe** | Gepinnte quantisierte ONNX-Gewichte: 118.453.870 Bytes (~113 MiB); Tokenizer- und Konfigurationsdateien kommen hinzu. |
| **Revision / Export** | `e8f8c211226b894fcb81acc59f3b34ba3efd5f42` / `onnx/model_quint8_avx2.onnx` |
| **Lizenz** | Apache-2.0 |
| **Vorab-Download** | Die [gepinnte Bereitstellungsanleitung](../testing/multilingual-model-provisioning.md) verwenden und das Paket über `TAXONOMY_EMBEDDING_MODEL_DIR` einhängen. |

### Was das Embedding-Modell leistet

- Konvertiert Text (Taxonomiebeschreibungen, Suchanfragen) in 384-dimensionale Vektoren
- Ermöglicht semantische Ähnlichkeitssuche (findet relevante Knoten nach Bedeutung, nicht nur nach Schlüsselwörtern)
- Verwendet Mean-Pooling und Einheitsnormalisierung, mit einem Eingabelimit von 128 Tokens und ohne Abfrage- oder Dokumentpräfix

Das Standardmodell ist in der [offiziellen Modellkarte](https://huggingface.co/sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2) beschrieben. Lokale Inferenz bleibt eine Opt-in-Funktion: Standardmäßig gelten `TAXONOMY_EMBEDDING_ENABLED=false` und `TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD=false`; die Auswahl von `LOCAL_ONNX` allein lädt das Modell nicht.

Das explizite Profil `BGE_SMALL_EN` unterstützt weiterhin das bisherige englische Modell mit CLS-Pooling, 512 Tokens und englischem Abfragepräfix. Die Bereitstellung verwendet `MODEL_PROFILE=BGE_SMALL_EN`, die Laufzeit `TAXONOMY_EMBEDDING_MODEL_PROFILE=BGE_SMALL_EN`. Ein Profilwechsel erfordert einen Neuaufbau des semantischen Index und das Verwerfen zwischengespeicherter Vektoren.

Bei den [nativen Korpusmessungen](../testing/local-onnx-multilingual-retrieval.md) mit echter Inferenz über den Katalog mit 2.572 Einträgen lagen alle sechs unveränderten deutschen/englischen Goldreferenzen auf Rang 1. `LocalOnnxPipelineIT` prüft die REST-Abnahme der paketierten Anwendung separat. Das ist begrenzte Evidenz, keine umfassende Abnahme der deutschen Suche: Eine vorab festgelegte deutsche Gehaltsabrechnungs-Paraphrase erreichte mit ihrer Referenz Rang 25; bei einem mehrdeutigen deutschen Fall wurde keine der beiden Referenzen gefunden.

### Was das Embedding-Modell NICHT leistet

- Sendet keine Daten an externe Server
- Generiert keinen Text und trifft keine Entscheidungen
- Entfernt personenbezogene Daten nicht automatisch aus Eingaben: Suchanfragen und indexierte Texte müssen der Datenrichtlinie der Bereitstellung entsprechen

---

<a id="human-oversight"></a>
## Menschliche Aufsicht

Die Anwendung ist als **Human-in-the-Loop**-System konzipiert:

| Phase | Rolle des Menschen |
|---|---|
| **Eingabe** | Der Architekt verfasst die Geschäftsanforderung — kontrolliert, was analysiert wird |
| **Analyseüberprüfung** | Der Architekt überprüft den bewerteten Taxonomiebaum — kann Bewertungen akzeptieren oder ablehnen |
| **Beziehungsvorschläge** | Die KI schlägt Architekturbeziehungen vor — der Architekt muss diese explizit akzeptieren |
| **Export** | Der Architekt löst den Export aus — überprüft die Ausgabe vor der Weitergabe |
| **Versionskontrolle** | Der Architekt committet DSL-Änderungen — vollständige Versionshistorie mit Zuordnung |

Ein gestarteter Auftrag kann ohne geöffneten Browser weiterlaufen und Ergebnisse speichern. Neuformulierung, Übernahme und Veröffentlichung haben eigene Prüfschritte.

---

<a id="limitations-and-risks"></a>
## Einschränkungen und Risiken

| Risiko | Gegenmaßnahme |
|---|---|
| **Halluzination** | Bewertungen werden stets zusammen mit dem vollständigen Taxonomiekontext angezeigt; Architekten können anhand des Katalogs verifizieren |
| **Bias** | Mehrere Anbieter stehen zur Kreuzvalidierung zur Verfügung; lokales Modell als Referenzwert verfügbar |
| **Datenleck** | Air-Gapped-Betrieb mit `LOCAL_ONNX` möglich; keine personenbezogenen Daten in Prompts erforderlich |
| **Verfügbarkeit** | Die Anwendung funktioniert ohne KI (Navigation, Suche, Export); nur die Analyse erfordert einen LLM |
| **Inkonsistenz** | Dieselbe Eingabe kann bei verschiedenen Anbietern oder Durchläufen unterschiedliche Bewertungen ergeben; dies ist eine inhärente Eigenschaft der LLM-Technologie |
| **Prompt-Injection** | Eingabetext ist größenbegrenzt (`TAXONOMY_LIMITS_MAX_BUSINESS_TEXT`); Prompt-Vorlagen werden vom Administrator verwaltet |

---

<a id="diagnostics-and-monitoring"></a>
## Diagnose und Überwachung

### KI-Statusanzeige

**Systemstatus** zeigt die gemeldeten Fähigkeiten des gewählten Anbieters. Lokale Embeddings können Analyse und Suche ermöglichen. Bei `CUSTOM_OPENAI` prüft Taxonomy zusätzlich den optionalen Modelllisten-Endpunkt des Servers. Eine erreichbare Modellliste belegt die Verbindung. Die Eignung des ausgewählten Modells lässt sich erst an einer tatsächlichen Anfrage prüfen. [Bedeutung der Statusanzeigen](AI_PROVIDERS.md)

### Admin-Diagnose-Endpunkt

`GET /api/diagnostics` setzt die Berechtigung `admin:diagnostics` voraus. Die Antwort enthält den ausgewählten Anbieter, Konfigurationsstatus und Aufrufstatistiken. [Anbieterdiagnose](AI_PROVIDERS.md)

### LLM-Kommunikationsprotokoll

Die Analyseoberfläche kann die für den jeweiligen Lauf verfügbaren Aufrufdetails anzeigen, darunter Prompt, aufgezeichnete Antwort, Anbieter, Dauer und Fehler. Darin können Text oder Auszüge der Anforderung stehen. Prüfen Sie vor einer Weitergabe den tatsächlichen Inhalt des ausgewählten Nachweises.


---

<a id="configuration-for-government-use"></a>
## Konfiguration für den behördlichen Einsatz

### Empfohlene Konfiguration

Für behördliche Bereitstellungen, die maximale Datensouveränität erfordern:

```bash
# Use local model — no external API calls
LLM_PROVIDER=LOCAL_ONNX

# Enable local embedding for semantic search
TAXONOMY_EMBEDDING_ENABLED=true

# Pre-download embedding model for air-gapped operation
TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD=false
TAXONOMY_EMBEDDING_MODEL_PROFILE=MULTILINGUAL_MINILM_L12
TAXONOMY_EMBEDDING_MODEL_DIR=/app/models/multilingual-minilm

# Enable audit logging
TAXONOMY_AUDIT_LOGGING=true

# Activate production profile
SPRING_PROFILES_ACTIVE=production,postgres
```

### Verarbeitung außerhalb des Anwendungsservers

Für generative Analysen im eigenen Netz lässt sich ein eigener [OpenAI-kompatibler Endpunkt](AI_PROVIDERS.md) konfigurieren. Bei einem gehosteten Dienst richten sich Verarbeitungsort, Aufbewahrung und zulässige Daten nach dem tatsächlich vereinbarten Endpunkt und den Vertragsbedingungen. Der Name des Anbieters allein bestätigt keinen Verarbeitungsort.


---

<a id="zeitplan-zur-einhaltung-der-ki-verordnung"></a>
## Unterlagen zur Bewertung des KI-Einsatzes

Für die Einsatzprüfung kann das Projekt die dokumentierte Modellanbindung, die Datenflüsse, die Rollen und die menschlichen Übernahmeschritte heranziehen. Zum Betriebsnachweis gehören der tatsächlich konfigurierte Endpunkt, die betroffenen Daten und die Vereinbarungen mit dem Modellbetreiber. Die rechtliche Einordnung erfolgt für den konkreten Einsatzzweck. [KI-Verordnung](https://eur-lex.europa.eu/eli/reg/2024/1689/oj/deu)

Das [KI-Kompetenzkonzept](AI_LITERACY_CONCEPT.md) enthält Übungen für Architektur, Projektleitung und Administration. Teilnahme und Verständniskontrollen dokumentiert die einsetzende Organisation.

<a id="bsi-konformität"></a>
## Unterlagen für eine BSI-orientierte Prüfung

Die [KI-Checkliste](BSI_KI_CHECKLIST.md) ordnet Produktfunktionen und vorgeschlagene Betriebsprüfungen ein. Für eine Einstufung des konkreten Systems werden die installierte Version und die örtlichen Nachweise benötigt.

## Verwandte Dokumentation

- [KI-Anbieter](AI_PROVIDERS.md) — detaillierte Anbieterkonfiguration und API-Schlüssel
- [KI-Kompetenzkonzept](AI_LITERACY_CONCEPT.md) — Schulungskonzept gemäß KI-VO Art. 4
- [BSI-KI-Checkliste](BSI_KI_CHECKLIST.md) — BSI-Kriterien-Checkliste für KI-Modelle
- [Datenschutz](DATA_PROTECTION.md) — Verarbeitung personenbezogener Daten und DSGVO-Konformität
- [Sicherheit](SECURITY.md) — Authentifizierung, Autorisierung und Sicherheitsarchitektur
- [Konfigurationsreferenz](CONFIGURATION_REFERENCE.md) — alle Umgebungsvariablen
- [Digitale Souveränität](DIGITAL_SOVEREIGNTY.md) — digitale Souveränität und openCode-Kompatibilität
