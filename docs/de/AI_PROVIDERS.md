# KI-Anbieter

Der Taxonomy Architecture Analyzer unterstützt mehrere LLM-Anbieter (Large Language Model) für KI-gestützte Analysen. Dieser Leitfaden beschreibt Auswahl, Konfiguration und Laufzeitüberwachung.

## Inhaltsverzeichnis

- [Überblick](#überblick)
- [Entwicklung und Ergebnisqualität](#entwicklung-und-ergebnisqualität)
- [Unterstützte Anbieter](#unterstützte-anbieter)
- [Eigener OpenAI-kompatibler Endpunkt](#eigener-openai-kompatibler-endpunkt)
- [Anbieterauswahl](#anbieterauswahl)
- [Anbieterüberschreibung pro Anfrage](#anbieterüberschreibung-pro-anfrage)
- [KI-Statusanzeige](#ki-statusanzeige)
- [LLM-Diagnose](#llm-diagnose)
- [Ratenbegrenzung und Drosselung](#ratenbegrenzung-und-drosselung)
- [Mock-Modus](#mock-modus)
- [Prompt-Vorlagen-Editor](#prompt-vorlagen-editor)
- [LLM-Kommunikationsprotokoll](#llm-kommunikationsprotokoll)
- [Timeout-Konfiguration](#timeout-konfiguration)
- [Umgebungsvariablen](#umgebungsvariablen)
- [Verwandte Dokumentation](#verwandte-dokumentation)

---

## Überblick

Der `LlmService` ist die zentrale Komponente für KI-Analysen. Er unterstützt acht eingebaute Anbieter und zusätzliche registrierte Erweiterungen sowie budgetbeschränkte Bewertung, Streaming-Analyse, Ratenbegrenzung, Diagnose und die Providerauswahl pro Anfrage.

---

## Entwicklung und Ergebnisqualität

Das Modell wird passend zur untersuchten Aufgabe gewählt. Ein kleineres
generatives Modell kann Analyse, Klärung, Prüfung, Speicherung und Export
durchlaufen, auch wenn seine Architekturvorschläge mehr menschliche Korrektur
benötigen. Die Funktionsentwicklung setzt weder die höchstmögliche Modellqualität
noch eine bestimmte GPU-Klasse voraus.

| Untersuchung | Geeignete Eingaben | Aussage |
|---|---|---|
| Deterministische Softwareprüfung | Vorbereitete oder aufgezeichnete Modellantworten und gezielte Fehlerfälle | Verhalten der geprüften Zustandswechsel, Validierung, Prüfschritte und Exporte |
| Prüfung mit einem realen Modell | Kleineres reales Modell mit repräsentativen, begrenzten Anforderungen | Kompatibilität dieses Modells/Servers mit dem geprüften Ablauf, Antwortformat und Eingabeumfang |
| Bewertung der Architekturqualität | Gleiche Fälle mit ausgewählten Modellen und menschlicher Prüfung | Vollständigkeit, Widersprüche, unbelegte Annahmen, Nutzen und Korrekturaufwand |

Vorbereitete Antworten und der [Mock-Modus](#mock-modus) messen keine reale
Modellqualität. Der einfache Mock-Modus liefert vorbereitete Bewertungen;
die vorhandenen [Szenario-Fixtures](../testing/scenario-acceptance.md) decken
jeweils weitergehende Abläufe ab. Ein leistungsfähigeres Modell kann bessere
Vorschläge liefern; dies ist an den tatsächlichen Aufgaben zu untersuchen und
folgt nicht allein aus Parameterzahl oder Hardware.

Für die Entwicklung mit einem realen Modell sind ausreichender Kontext für
repräsentative Eingaben, das erwartete strukturierte Antwortformat und vertretbare
Laufzeiten erforderlich. Den [Schnittstellenvertrag des eigenen Modellservers](../dev/custom-llm-de.md)
und seine Kontextgrenzen aufeinander abstimmen. Fehlerhafte oder unvollständige
Antworten bleiben als Fehler sichtbar und werden nicht als gültige negative
Befunde übernommen. Modellabhängiges Verhalten ist nach einem Modellwechsel
erneut zu prüfen. `LOCAL_ONNX` liefert Embeddings und keine generativen Antworten;
es ersetzt diese Prüfungen mit einem generativen Modell nicht.

Der [Evaluationsplan](../research/evaluation.md) trennt technische Nachweise von
Architekturqualität. [Copilot und Autopilot](COPILOT_AUTOPILOT.md) beschreibt die
geltenden Automatisierungs- und Kostenregeln; ein selbst betriebener Endpunkt gilt
nicht automatisch als ohne aufruf- oder tokenabhängige Abrechnung betrieben.

---

## Unterstützte Anbieter

| Anbieter | Standardmodell | Konfiguration | API-Key erforderlich |
|---|---|---|---|
| **Google Gemini** | gemini-3-flash-preview | `GEMINI_API_KEY` | Ja |
| **OpenAI** | gpt-4o-mini | `OPENAI_API_KEY` | Ja |
| **DeepSeek** | deepseek-chat | `DEEPSEEK_API_KEY` | Ja |
| **Qwen** (Alibaba) | qwen-plus | `DASHSCOPE_API_KEY` | Ja |
| **Llama** | llama3.1-70b | `LLAMA_API_KEY` | Ja |
| **Mistral** | mistral-small-latest | `MISTRAL_API_KEY` | Ja |
| **CUSTOM_OPENAI** | vom Betreiber festgelegt | `CUSTOM_LLM_URL`, `CUSTOM_LLM_MODEL`, optional `CUSTOM_LLM_API_KEY` | Nein |
| **LOCAL_ONNX** | paraphrase-multilingual-MiniLM-L12-v2 | lokale Embedding-Einstellungen | Nein |

`CUSTOM_OPENAI` bindet ein generatives LLM über die OpenAI-kompatible Chat-Completions-Schnittstelle an. `LOCAL_ONNX` ist davon zu unterscheiden: Es liefert lokale Ähnlichkeitsbewertungen auf Basis von Embeddings und erzeugt keine textuellen LLM-Antworten.
Embedding-Inferenz ist standardmäßig deaktiviert. Für `LOCAL_ONNX` sind
`LLM_PROVIDER=LOCAL_ONNX` und `TAXONOMY_EMBEDDING_ENABLED=true` zu setzen;
ein lesbares vorab geladenes Modellverzeichnis oder ein ausdrücklich
zugelassener Laufzeitdownload ist ebenfalls nötig. Die automatische
Vektorindizierung von Knoten/Relationen startet bei aktivierten Embeddings
unabhängig von `LLM_PROVIDER`; reine Katalog-Worker bauen keinen globalen
Embedding-Index auf. Für ein generatives LLM zusammen mit lokaler semantischer
Suche behalten Sie `LLM_PROVIDER=CUSTOM_OPENAI` (oder Ihren anderen generativen
Provider) bei und aktivieren Embeddings separat. `LOCAL_ONNX` bleibt der Provider
für lokale embeddingbasierte Ähnlichkeitsbewertungen. Diese Startinitialisierung
ersetzt kein geprüftes Wiederherstellungsverfahren für andere Lucene-Indizes.

Das Standard-Embedding-Profil ist `MULTILINGUAL_MINILM_L12`: 384 Dimensionen, normalisiertes Mean-Pooling, höchstens 128 Tokens und kein Abfrage- oder Dokumentpräfix. `TAXONOMY_EMBEDDING_MODEL_PROFILE` wählt den passenden Laufzeitvertrag; die [gepinnte Bereitstellungsanleitung](../testing/multilingual-model-provisioning.md) beschreibt das Modellpaket. `TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD=false` bleibt der Standard. Das explizite Profil `BGE_SMALL_EN` erhält das bisherige englische Modell; bei einem Profilwechsel müssen der semantische Index neu aufgebaut und zwischengespeicherte Vektoren verworfen werden.

---

## Eigener OpenAI-kompatibler Endpunkt

Mit `CUSTOM_OPENAI` kann Taxonomy einen selbst betriebenen oder anderweitig vom Betreiber kontrollierten Modellserver verwenden:

```bash
export LLM_PROVIDER=CUSTOM_OPENAI
export CUSTOM_LLM_URL=https://llm.example.internal/v1/chat/completions
export CUSTOM_LLM_MODEL=architecture-model
```

Die Authentifizierung ist optional:

```bash
export CUSTOM_LLM_API_KEY=geheimer-token
```

Ohne API-Key sendet Taxonomy keinen `Authorization`-Header. Mit konfiguriertem Key wird Bearer-Authentifizierung verwendet. URL und Modell sind Pflichtangaben. Geführte Helm-/Native-Prüfungen verlangen HTTPS für Nicht-Loopback-Ziele und weisen eingebettete Zugangsdaten, Query und Fragmente zurück. Serverzertifikat/CA-Vertrauen und Netzfreigaben sind einzurichten; ein Modellserver in einem anderen Pod/Container ist kein Loopback. HTTP ist dort nur für exakte lokale Loopback-Adressen zulässig.

Der [Leitfaden für ein eigenes OpenAI-kompatibles LLM](../dev/custom-llm-de.md) enthält den JSON-Vertrag, Docker-Beispiele, Sicherheitshinweise und eine Fehlerbehebung.

---

## Anbieterauswahl

Die Auswahl folgt dieser Priorität:

1. **Überschreibung pro Anfrage** — Auswahl im Frontend für einen einzelnen Aufruf.
2. **Explizite Konfiguration** — `LLM_PROVIDER` beziehungsweise `llm.provider`.
3. **Automatische Erkennung** — erste vollständige Konfiguration in dieser Reihenfolge:
   - GEMINI → OPENAI → DEEPSEEK → QWEN → LLAMA → MISTRAL → CUSTOM_OPENAI
4. **Standard** — GEMINI, wenn keine Providerkonfiguration erkannt wird.

Für die üblichen Cloud-Anbieter wird der jeweilige API-Key geprüft. Bei `CUSTOM_OPENAI` werden eine gültige `CUSTOM_LLM_URL` und ein nicht leeres `CUSTOM_LLM_MODEL` verlangt; der API-Key bleibt optional.

### Aktiven Anbieter prüfen

```bash
curl http://localhost:8080/api/ai-status
```

Beispiel:

```json
{
  "available": true,
  "provider": "Custom OpenAI-compatible",
  "connectionStatus": "REACHABLE",
  "availableProviders": ["LOCAL_ONNX", "CUSTOM_OPENAI"]
}
```

`availableProviders` führt `LOCAL_ONNX` auch dann als auswählbaren Anbieter,
wenn Embedding-Inferenz noch nicht aktiviert oder das Modell nicht verfügbar
ist. Die Auswahl belegt keine Betriebsbereitschaft; prüfen Sie
`GET /api/embedding/status` und eine echte lokale Bewertungs-/Suchprobe.
Cloud-Anbieter werden bei vorhandenem API-Key ergänzt; `CUSTOM_OPENAI`
erscheint bei vollständiger und gültiger URL-/Modellkonfiguration.

---

## Anbieterüberschreibung pro Anfrage

Das Frontend kann für einen einzelnen Analyseaufruf einen Provider auswählen:

1. `llmService.setRequestProvider(provider)` speichert die Auswahl vor der Analyse.
2. `getActiveProvider()` wertet zuerst diese anfragebezogene Auswahl aus.
3. `llmService.clearRequestProvider()` entfernt sie in einem `finally`-Block.

Damit lassen sich Ergebnisse verschiedener Provider vergleichen, ohne die globale Deployment-Konfiguration zu ändern.

---

## KI-Statusanzeige

Die Navigationsleiste zeigt den aktuellen KI-Zustand:

| Badge | Zustand | Bedeutung |
|---|---|---|
| 🟢 **AI: [Anbietername]** | Vollständig | Ein generativer HTTP-Provider oder der Mock-Modus ist verfügbar. |
| 🟡 **AI: [Anbietername]** | Eingeschränkt | Lokale, embeddingbasierte Analyse ist verfügbar. |
| 🔴 **AI: Unavailable** | Nicht verfügbar | Dem gewählten Provider fehlt eine Pflichtkonfiguration und es ist kein nutzbarer lokaler Fallback geladen. |
| ⚠️ **AI: Unknown** | Fehler | Die Statusabfrage ist fehlgeschlagen oder die Anwendung startet noch. |

Für den aktiven Anbieter `CUSTOM_OPENAI` prüft Taxonomy den `/models`-Endpunkt des konfigurierten Servers mit einer zeitlich begrenzten `GET`-Anfrage und speichert das Ergebnis kurz zwischen. Grün **Server erreichbar** bedeutet, dass der Server geantwortet hat; es belegt noch nicht, dass das ausgewählte Modell eine Antwort erzeugen kann. Verbindungsfehler und abgelehnte Zugangsdaten werden rot angezeigt. Unterstützt der Server den optionalen Models-Endpunkt nicht, bleibt die Anzeige gelb; eine Analyse kann trotzdem versucht werden. Die Prüfung erzeugt keine Modellantwort. Prüfen Sie `CUSTOM_LLM_URL` und `CUSTOM_LLM_MODEL`. Ein fehlender `CUSTOM_LLM_API_KEY` ist bei einem vertrauenswürdigen, nicht authentifizierten Server zulässig.

---

## LLM-Diagnose

Das Diagnosepanel für Administratoren zeigt:

- aktiven Provider;
- Vorhandensein der erforderlichen Verbindungskonfiguration;
- ein maskiertes API-Key-Präfix, wenn ein echter Key konfiguriert ist;
- Gesamtzahl erfolgreicher und fehlgeschlagener Aufrufe;
- Zeitpunkt und Ergebnis des letzten Aufrufs;
- letzten Fehler.

```bash
curl -u admin:password http://localhost:8080/api/diagnostics
```

Mit **Test Connection** kann eine echte Testanfrage gesendet werden.

---

## Ratenbegrenzung und Drosselung

### Ausgehende LLM-Drosselung

Jedes HTTP-Gateway besitzt eine unabhängige Sliding-Window-Drosselung. Providerspezifische Einstellungen folgen diesem Schema:

```text
llm.rpm.<provider-id-in-kleinbuchstaben>
```

Für den eigenen Provider lautet die Einstellung:

```text
llm.rpm.custom_openai
```

Der Standardwert für den eigenen Endpunkt ist `0`, also keine ausgehende RPM-Begrenzung. Das Gemini-Gateway behält seinen am Free Tier orientierten Standard.

### Eingehende Ratenbegrenzung

`TAXONOMY_RATE_LIMIT_PER_MINUTE` begrenzt zugelassene LLM-gestützte Aufrufe je stabiler authentifizierter Identität. Verifizierte lokale und STABLE-Keycloak-Anmeldungen teilen ein Kontingent je stabiler Principal-ID. Im LEGACY-Modus teilen Keycloak-Browser- und Bearer-Anmeldungen die unveränderliche Issuer/Subject-Identität (`iss`/`sub`). Abgewiesene Aufrufe, Forwarding-Header und Peer-Adressen definieren oder verbrauchen kein Budget. HTTP `429` enthält `Retry-After` und `Cache-Control: no-store`. Die In-Memory-Zähler gelten je Anwendungsinstanz, nicht clusterweit.

---

## Mock-Modus

Der Mock-Modus umgeht echte LLM-Aufrufe:

```bash
LLM_MOCK=true
```

Er liefert deterministisch vorbereitete Bewertungen, benötigt keinen API-Key und ist für Tests, Screenshots sowie Offline-Entwicklung vorgesehen.

---

## Prompt-Vorlagen-Editor

Im **Admin-Modus → Prompt-Vorlagen** können Administratoren die fachlichen Anweisungen ohne neues Deployment ändern. Das umfasst auch die Wiederverwendungsprüfung, die Relationssuche, den Architekturdialog, Vorschläge zum Architekturfokus, die Reformulierung mit Abgleich und die Einordnung von E-Mail-Betreffzeilen.

Taxonomy speichert die Änderungen in der gemeinsamen Datenbank. Sie gelten nach einem Neustart und auf weiteren Instanzen derselben Installation. Mit **Auf Standard zurücksetzen** wird wieder die ausgelieferte Vorlage verwendet. Neue Reformulierungen übernehmen die zu diesem Zeitpunkt gültigen Vorlagen für Synthese und Abgleich. Eine bereits gespeicherte Reformulierung verwendet bei der Wiederaufnahme ihre eingefrorenen Vorlagen.

Gespeicherte Relationsanalysen sind ebenfalls an ihre fachlichen Anweisungen gebunden. Weichen die aktuellen Anweisungen davon ab, meldet die Wiederaufnahme einen Konflikt. Starten Sie eine neue Analyse, um die geänderten Vorlagen anzuwenden. Bereits vorbereitete verteilte Relationsaufgaben arbeiten mit ihren eingefrorenen Anweisungen weiter. Die ausgelieferten Standardvorlagen bleiben mit bisherigen gespeicherten Analysen kompatibel.

Eine Datenbanksicherung umfasst die gespeicherten Vorlagenänderungen. Im Einstellungsexport der Anwendung fehlen sie. Bei einem Umzug mit angepassten Vorlagen gehört deshalb die Anwendungsdatenbank zur Sicherung.

Die Anwendung ergänzt technische Vorgaben zum Antwortformat und validiert Kandidatenidentitäten und Belegstellen. In der Wiederverwendungsprüfung bewertet der Anbieter kleine Gruppen gleichartiger Kandidaten und wählt Belegstellen aus dem vorgegebenen Text. Taxonomy übernimmt die ausgewählten Textstellen aus den Originalen.

---

## LLM-Kommunikationsprotokoll

Das Kommunikationsprotokoll zeichnet Prompt und generierten Rohtext der Analyseaufrufe auf. Es hilft bei fehlerhaften Antwortformaten, unerwarteten Bewertungen und der Optimierung der Prompts. Geheimnisse und Authorization-Header werden nicht in den Prompttext geschrieben.

---

## Timeout-Konfiguration

Die Laufzeiteinstellung `llm.timeout.seconds` steuert das HTTP-Lese-Timeout. `llm.retry.max` bestimmt die Wiederholungsversuche bei geeigneten Serverfehlern und Timeouts.

```bash
curl -u admin:password -X PUT \
  -H "Content-Type: application/json" \
  -d '{"llm.timeout.seconds": 90, "llm.retry.max": 2}' \
  http://localhost:8080/api/preferences
```

Selbst betriebene Modelle können beim erstmaligen Laden ein längeres Timeout benötigen.

---

## Umgebungsvariablen

| Variable | Beschreibung |
|---|---|
| `LLM_PROVIDER` | Explizite Providerauswahl einschließlich `CUSTOM_OPENAI` und `LOCAL_ONNX` |
| `LLM_MOCK` | Deterministischen Mock-Modus aktivieren |
| `GEMINI_API_KEY` | Google-Gemini-API-Key |
| `OPENAI_API_KEY` | OpenAI-API-Key |
| `DEEPSEEK_API_KEY` | DeepSeek-API-Key |
| `DASHSCOPE_API_KEY` | Alibaba-DashScope-API-Key für Qwen |
| `LLAMA_API_KEY` | Llama-API-Key |
| `MISTRAL_API_KEY` | Mistral-API-Key |
| `CUSTOM_LLM_URL` | Vollständiger eigener OpenAI-kompatibler Chat-Completions-Endpunkt |
| `CUSTOM_LLM_MODEL` | An den eigenen Endpunkt gesendete Modellkennung |
| `CUSTOM_LLM_API_KEY` | Optionaler Bearer-Token für den eigenen Endpunkt |
| `TAXONOMY_RATE_LIMIT_PER_MINUTE` | Zugelassene LLM-Aufrufe je stabiler authentifizierter Identität und Minute |

Die [Konfigurationsreferenz](CONFIGURATION_REFERENCE.md) enthält die maßgebliche Zuordnung zu Spring-Properties.

---

## Verwandte Dokumentation

- [Eigenes OpenAI-kompatibles LLM](../dev/custom-llm-de.md)
- [Konfigurationsreferenz](CONFIGURATION_REFERENCE.md)
- [Einstellungen](PREFERENCES.md)
- [Sicherheit](SECURITY.md)
- [API-Referenz](API_REFERENCE.md)
