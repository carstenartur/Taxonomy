# Taxonomy Architecture Analyzer — Konfigurationsreferenz

Dies ist das kanonische Verzeichnis der betriebsrelevanten Umgebungsvariablen der Taxonomy-Anwendung. Ein Vertragstest gleicht die Tabellen mit Spring-Property-Dateien, direkten `@Value`-Bindings, Feature-Flags und `@ConfigurationProperties` ab.

Umgebungsvariablen haben Vorrang vor `application*.properties`. `SPRING_DATASOURCE_URL` und `TAXONOMY_DATASOURCE_URL` setzen dieselbe Spring-Eigenschaft; pro Installation nur eine davon verwenden.

Profilabhängige Standards:

| Profil | Wesentliche Standards |
|---|---|
| Standard / `hsqldb` | HSQLDB im Speicher, `ddl-auto=create`, Lucene `local-heap`, Indexstrategie `sync`, SpringDoc aktiv |
| `production` | `ddl-auto=update`, Lucene `local-filesystem`, `write-sync`, Audit und Passwortwechsel aktiv, SpringDoc aus |
| `kubernetes` | `ddl-auto=validate`, standardmäßig `local-heap`, `write-sync`, Audit aktiv, SpringDoc aus |
| `keycloak` | lokale Benutzer-/Passwortverwaltung und direkte Word-Links aus |

Git-gestützte Einstellungen (`taxonomy.llm.*`, `taxonomy.analysis.min-score`, `taxonomy.dsl.*`, `taxonomy.limits.max-*`, `taxonomy.diagram.policy` und das Request-Limit) übernehmen die Umgebung bei ihrer ersten Initialisierung. Später gespeicherte Admin-Werte haben Vorrang, bis sie erneut geändert werden.

`DOMAIN`, `JAVA_OPTS` und OpenTelemetry-Agentvariablen gehören zu Deployment-Hüllen und stehen in deren Anleitungen. Zugangsdaten gehören in den Secret Store.

## Start, Profile und Lebenszyklus

| Variable | Property / Gültigkeit | Standard | Bedeutung |
|---|---|---|---|
| `PORT` | `server.port` | `8080` | HTTP-Port. |
| `SPRING_PROFILES_ACTIVE` | Spring-Profile | `hsqldb` | Kommagetrennte Profile, etwa `production,postgres`. |
| `TAXONOMY_INIT_ASYNC` | `taxonomy.init.async` | `false`; im Profil `kubernetes` `true` | Anmeldung und Oberfläche sind während der Katalog- und Indexvorbereitung erreichbar. HTTP-Readiness gibt den Webzugriff frei; katalogabhängige APIs warten weiter auf erfolgreich vorbereitete Daten und Indizes. `/api/status/startup` meldet Funktionsbereitschaft und Fortschritt. |
| `TAXONOMY_INIT_RELOAD_EXISTING` | `taxonomy.init.reload-existing` | `false` | Erzwingt einen destruktiven Katalogneuimport; nur nach Sicherung. |
| `TAXONOMY_LAZY_INIT` | `spring.main.lazy-initialization` | `true` | Initialisiert die meisten Beans erst bei Bedarf. |
| `TAXONOMY_THYMELEAF_CACHE` | `spring.thymeleaf.cache` | `true` | Template-Cache. |
| `TAXONOMY_UI_CUSTOM_STYLESHEET` | `taxonomy.ui.custom-stylesheet` | leer | Pfad zu einer betreiberseitigen CSS-Datei; siehe [Gestaltung](CUSTOM_STYLES.md). |
| `TAXONOMY_SPRINGDOC_ENABLED` | SpringDoc API/UI | Basis `true`; Produktion/Kubernetes `false` | Schaltet OpenAPI und Swagger UI technisch ein oder aus. |
| `TAXONOMY_FORWARD_HEADERS_STRATEGY` | Kubernetes: `server.forward-headers-strategy` | `framework` | Verarbeitung vertrauenswürdiger Ingress-Header. |
| `TAXONOMY_SHUTDOWN_TIMEOUT` | Kubernetes: Shutdown-Phase | `30s` | Graceful-Shutdown-Frist. |
| `TAXONOMY_LOG_FILE` | Kubernetes: `logging.file.name` | leer | Optionale Logdatei; bei read-only Containern leer lassen. |
| `TAXONOMY_CATALOGUE_RESOURCE` | `taxonomy.catalogue.resource` | mitgelieferter C3-Katalog | Excel-Basiskatalog und Report-Provenienz. |
| `TAXONOMY_CATALOGUE_OVERLAY_ENABLED` | `taxonomy.catalogue.overlay.enabled` | `true` | Wendet das versionierte, strikt validierte JSON-Overlay auf die Excel-Basis an und gleicht persistierte Knoten idempotent ab. |
| `TAXONOMY_CATALOGUE_OVERLAY_RESOURCE` | `taxonomy.catalogue.overlay-resource` | `classpath:data/nato-taxonomy.json` | Overlay mit expliziten Elternkorrekturen, Produktrollen, Sekundärklassifikationen und Review-Metadaten. |
| `TAXONOMY_REPORT_TIME_ZONE` | `taxonomy.report.time-zone` | `Europe/Berlin` | Zeitzone der Berichte. |
| `TAXONOMY_MAIL_STATUS_PORTAL_URL` | `taxonomy.mail.status-portal-url` | leer | Optionale HTTPS-Adresse eines separaten Statusportals für E-Mail-Aufträge. Neue Bestätigungen enthalten die URL-kodierte persönliche JSON-Statusadresse im Fragment `#status=`. Nur dem Portalursprung erlaubt Taxonomy den CORS-Lesezugriff auf diese Route. Ohne Wert verwenden Bestätigungen die integrierte Statusseite. Siehe [E-Mail-Aufträge](MAIL_ANALYSIS.md). |
| `TAXONOMY_EXPORT_PUBLIC_BASE_URL` | `taxonomy.export.public-base-url` | leer | Optionale vertrauenswürdige öffentliche Anwendungsadresse für Bearbeitungslinks zu gespeicherten Anforderungen in Visio-Exporten. Eine absolute HTTP(S)-URL mit gegebenenfalls vorhandenem Deployment-Kontextpfad verwenden, ohne Zugangsdaten, Query, Fragment oder kodierten Pfad. Bei leerem Wert ist der Link nicht verfügbar; normale Anmeldung und Berechtigungsprüfung gelten weiterhin. |
| `GIT_COMMIT` | `git.commit.id` | leer | Bevorzugter Quell-Commit der Report-Provenienz. |
| `GITHUB_SHA` | Fallback für `git.commit.id` | `unknown` | CI-Fallback, wenn `GIT_COMMIT` fehlt. |
| `TAXONOMY_SCHEMA_MIGRATION_ENABLED` | `taxonomy.schema-migration.enabled` | `true` | Portable idempotente Schema-Vertragsmigrationen. |
| `TAXONOMY_COMMIT_INDEX_SEARCH_REBUILD_EMPTY` | `taxonomy.commit-index.search-rebuild-empty` | `true` | Prüft beim Start den vollständigen Inhalt und Geltungsbereich des Commit-Suchindexes und repariert fehlende/veraltete Indizes. `false` umgeht sämtliche Startprüfungen und Wiederherstellung; nur für einen kontrollierten Diagnosestart verwenden. |
| `TAXONOMY_JGIT_STORAGE_LEGACY_ADOPTION` | `taxonomy.jgit-storage.legacy-adoption` | `false` | Einmalige, fail-closed Altschema-Adoption nach Backup und Preflight. |
| `TAXONOMY_GIT_BOOTSTRAP` | `taxonomy.git.bootstrap` | `true` | Erzeugt bei leerem Systemrepository den ersten `draft`-Commit. |
| `TAXONOMY_FEATURES_MULTI_REPOSITORY_API_ENABLED` | `taxonomy.features.multi-repository-api.enabled` | `false` | Aktiviert die opt-in `/api/repositories`-Oberfläche. |
| `TAXONOMY_PLUGINS_DYNAMIC_ENABLED` | `taxonomy.plugins.dynamic.enabled` | `false` | Aktiviert den durch ADMIN und CSRF geschützten Laufzeitlebenszyklus zustandsloser Export-/Renderer-Plugins auf einer Einzelinstanz. Zustandsbehaftete Feature-JARs bleiben auf den Anwendungsstart beschränkt. |
| `TAXONOMY_PLUGINS_DYNAMIC_CLUSTERED` | `taxonomy.plugins.dynamic.clustered` | `false` | Kennzeichnet eine geteilte/Cluster-Installation und sperrt dynamische Lebenszyklusoperationen. Nichtlokaler Analysetransport oder eine Laufzeitrolle ungleich `all` erzwingen diese Sperre auch unabhängig von diesem Schalter. |
| `TAXONOMY_BACKUP_ENABLED` | `taxonomy.backup.enabled` | `false` | Aktiviert die Schreibgrenze für portable Sicherungen. Alle Instanzen derselben Datenbank müssen denselben Wert verwenden. Öffentlicher Export/Restore ist noch nicht freigegeben. |
| `TAXONOMY_BACKUP_WRITER_LEASE_SECONDS` | `taxonomy.backup.writer-lease-seconds` | `300` | Maximale Laufzeit eines Schreibabschnitts in Sekunden (1–1800). Abgelaufene Writer werden vor dem Commit abgewiesen. |
| `TAXONOMY_BACKUP_STARTUP_WAIT_SECONDS` | `taxonomy.backup.startup-wait-seconds` | `30` | Maximale Wartezeit auf die Startsperre in Sekunden. Ein fehlgeschlagener Start behält die Sperre bis zur ausdrücklichen Operator-Wiederherstellung. |
| `TAXONOMY_BACKUP_DIRECTORY` | `taxonomy.backup.directory` | `./data/backups` | Dauerhaftes privates gemeinsames Volume für alle Instanzen; atomare Umbenennung muss unterstützt sein. |
| `TAXONOMY_BACKUP_SOURCE_CONTENT_DIRECTORY` | `taxonomy.backup.source-content-directory` | `./data/source-content` | Wurzel der aufbewahrten Quellversionsdateien für den ausdrücklich aktivierten Standexport-Vorabstand; fehlende oder veränderte Originaldaten lassen die Sicherung scheitern. Getrennt vom Archivvolume. |
| `TAXONOMY_BACKUP_KEYSET_FILE` | `taxonomy.backup.keyset-file` | `empty / leer` | Extern eingebundene schreibgeschützte Tink-Streaming-AEAD-Schlüsseldatei außerhalb des Sicherungsverzeichnisses. Leer deaktiviert Secrets-Exporte. |
| `TAXONOMY_BACKUP_HEAVY_CONCURRENCY` | `taxonomy.backup.jobs.heavy-concurrency` | `1` | Installationsweit gleichzeitige Historien-/Installationsaufträge (1–8). |
| `TAXONOMY_BACKUP_CURRENT_CONCURRENCY` | `taxonomy.backup.jobs.current-concurrency` | `2` | Installationsweit gleichzeitige Stand-/Versionsaufträge (1–32). |
| `TAXONOMY_BACKUP_QUEUE_CAPACITY` | `taxonomy.backup.jobs.queue-capacity` | `64` | Maximale Anzahl wartender Aufträge (1–1000); ein aktiver Export je Principal. |
| `TAXONOMY_BACKUP_JOB_LEASE_SECONDS` | `taxonomy.backup.jobs.lease-seconds` | `30` | Worker-Lease nach Datenbankzeit (1–1800 Sekunden); abgelaufene Eigentümer dürfen nicht veröffentlichen. |
| `TAXONOMY_BACKUP_RETENTION_HOURS` | `taxonomy.backup.jobs.retention-hours` | `24` | Aufbewahrung abgeschlossener Aufträge und Archive, höchstens 720 Stunden. |
| `TAXONOMY_BACKUP_MAX_RETAINED_BYTES` | `taxonomy.backup.jobs.max-retained-bytes` | `68719476736` | 64 GiB Kontingent für aufbewahrte Archive; abgelaufene Dateien zählen bis zur erfolgreichen Löschung. |
| `TAXONOMY_BACKUP_MAX_TEMPORARY_BYTES` | `taxonomy.backup.jobs.max-temporary-bytes` | `77309411328` | 72 GiB temporäres Kontingent, 24 GiB reserviert je Worker. Fehlgeschlagene Aufträge behalten die Reservierung bis zur Bereinigung. Mindestens 24 GiB. |

Die mitgelieferte Arbeitsmappe `data/bilingual/C3_Taxonomy_Catalogue_25AUG2025.xlsx` enthält deutsche Projektübersetzungen in den Spalten `Title DE` und `Description DE`. Die Quellausgabe liegt unter `data/C3_Taxonomy_Catalogue_25AUG2025.xlsx`. Bei einer Standardinstallation mit gespeicherter Originalausgabe oder der früheren Ausgabe mit deutschen Titeln ergänzt der Startvorgang passende bestehende Knoten um die Übersetzungen. Die erste vollständig zweisprachige Ausgabe erhält beim selben Abgleich die korrigierte deutsche Vergabebeschreibung von BP-1101. Manuell geänderte Übersetzungen bleiben erhalten. Frühere Kataloggenerationen bleiben für historische Projekte abrufbar. Eigene Arbeitsmappen können die beiden Übersetzungsspalten an beliebiger Stelle zwischen benannten Spalten einfügen. Fehlt eine Übersetzung, zeigt die deutsche Oberfläche den englischen Text.

Die deutschen Beschreibungen sind maschinell erstellte und stichprobenweise redigierte Arbeitsübersetzungen. Im Taxonomiebaum zeigt der Titel beim Überfahren das englische Original. Im Architektureditor lässt sich die zweisprachige Katalogdefinition im Abschnitt **Katalogeintrag** öffnen.

Beim vollständigen DSL-Katalogexport und bei der Übernahme aus einer gebundenen Katalogrevision bleiben die Seitenkennung und die Quell-UUID des Elements erhalten. Die UUID steht in `x-catalogue-uuid`. Eine native ADMBw-Referenz wird anhand des tatsächlichen Zielkatalogs zugeordnet.

### Katalogwurzeln konfigurieren

Das optionale Arbeitsblatt `Catalogue Definition` legt die Datenblätter, Wurzelkennungen, DSL-Elementtypen und zulässigen Relationsrichtungen fest. Arbeitsmappen ohne dieses Blatt verwenden die acht Standardwurzeln. Die folgenden Zeilen ergänzen eine Museumssammlung.

| Spalte A | Spalte B | Spalte C | Spalte D |
|---|---|---|---|
| `catalogue-definition-v1` | `museum-1` | `standard-v1` | |
| `root` | `Museum Collections` | `MC` | `MuseumCollection` |
| `direction` | `MC` | `USES` | `IP` |

Mit `empty` in C1 werden sämtliche Wurzeln und ihre Richtungen in der Arbeitsmappe angegeben. Jedes deklarierte Datenblatt muss existieren. Die üblichen Spalten **Page**, **Title** und **Parent** enthalten Knotenkennung, Titel und unmittelbaren Elternknoten. Als Elternreferenz sind Knotenkennung und UUID zulässig. Jede Richtung nennt eine Quellwurzel, einen unterstützten Relationstyp und eine Zielwurzel. Unbekannte Relationstypen führen zu einem Importfehler. Die Tiefen-, Aufruf- und Arbeitsgrenzen gelten auch für neue Wurzeln. Der Relationsbericht weist den ungeprüften Ast aus, wenn eine Grenze die Suche unterbricht.

Das Journal bewahrt die tatsächlich verwendeten Arbeitsmappen und Overlays auf. Ein Projekt mit gespeicherter Katalogrevision kann diese Fassung nach einem weiteren Import erneut lesen. Zur gezielten Verteilung eines neuen Teilbaums die Wurzelkennung bei den zuständigen Worker-Shards eintragen.

## Signaturen der Modell-Git-Commits

Diese Einstellungen gelten für die von Taxonomy intern erzeugten Modell-Commits in persönlichen und zentralen Repositories. [Signierte Modell-Commits](MODEL_COMMIT_SIGNING.md) beschreibt die Bereitstellung der Schlüssel, das Vertrauen in öffentliche Schlüssel und die Rotation.

| Variable | Property / Gültigkeit | Standard | Bedeutung |
|---|---|---|---|
| `TAXONOMY_GIT_SIGNING_ENABLED` | `taxonomy.git.signing.enabled` | `false` | Signiert neue Modell-Commits mit dem vom Betreiber bereitgestellten OpenPGP-Dienstschlüssel. Ungültige Signaturkonfiguration führt zum Fehler. |
| `TAXONOMY_GIT_SIGNING_SECRET_KEY_FILE` | `taxonomy.git.signing.secret-key-file` | leer | Pfad zum extern eingebundenen privaten OpenPGP-Schlüssel. Schlüssel außerhalb von Git und Sicherungen halten. |
| `TAXONOMY_GIT_SIGNING_PASSPHRASE` | `taxonomy.git.signing.passphrase` | leer | Passphrase eines verschlüsselten privaten Schlüssels; über den Secret Store bereitstellen. |
| `TAXONOMY_GIT_SIGNING_TRUSTED_PUBLIC_KEY_FILES` | `taxonomy.git.signing.trusted-public-key-files` | leer | Kommagetrennte Pfade vertrauenswürdiger öffentlicher OpenPGP-Schlüssel zur Prüfung eingehender Historien. |
| `TAXONOMY_GIT_SIGNING_TRUSTED_PUBLIC_KEY_DIRECTORY` | `taxonomy.git.signing.trusted-public-key-directory` | leer | Verzeichnis zusätzlicher vertrauenswürdiger öffentlicher OpenPGP-Schlüssel. |
| `TAXONOMY_GIT_SIGNING_REQUIRE_SIGNATURES` | `taxonomy.git.signing.require-signatures` | `false` | Lehnt bei Aktivierung unsignierte eingehende Commits ab. Vorhandene Signaturen werden auch bei deaktivierter Signierung und Signaturpflicht geprüft. |

## Datenbank und Suche

Die HSQLDB-Poolvariablen gelten nur im HSQLDB-Profil; PostgreSQL, MSSQL und Oracle haben derzeit feste Profilwerte.

| Variable | Property / Gültigkeit | Standard | Bedeutung |
|---|---|---|---|
| `TAXONOMY_DATASOURCE_URL` | `spring.datasource.url` über DB-Profile | profilabhängig | Taxonomy-Alias der JDBC-URL. |
| `SPRING_DATASOURCE_URL` | direkte Spring-Bindung | leer | JDBC-URL, unter anderem im Helm-Chart; überschreibt den Alias. |
| `SPRING_DATASOURCE_USERNAME` | `spring.datasource.username` | profilabhängig | Datenbankkonto. |
| `SPRING_DATASOURCE_PASSWORD` | `spring.datasource.password` | Entwicklungswert des Profils | Produktiv aus einem Secret setzen. |
| `TAXONOMY_DB_MIN_IDLE` | HSQLDB Hikari | `1` | Minimale Idle-Verbindungen. |
| `TAXONOMY_DB_MAX_POOL_SIZE` | HSQLDB Hikari | `4` | Maximale Poolgröße. |
| `TAXONOMY_DB_CONNECTION_TIMEOUT_MS` | HSQLDB Hikari | `30000` | Connection-Timeout in Millisekunden. |
| `TAXONOMY_DDL_AUTO` | `spring.jpa.hibernate.ddl-auto` | Basis `create`; Produktion `update`; Kubernetes `validate` | Schemaaktion; `create` nie mit persistenten Daten. |
| `TAXONOMY_SEARCH_DIRECTORY_TYPE` | Hibernate Search | Basis/Kubernetes `local-heap`; Produktion `local-filesystem` | In-Memory- oder Dateispeicher; keine Mehrreplikat-Koordination. |
| `TAXONOMY_SEARCH_DIRECTORY_ROOT` | Hibernate Search | `/app/data/lucene-index` | Wurzel für `local-filesystem`. |
| `TAXONOMY_SEARCH_SYNC_STRATEGY` | Hibernate Search | Basis `sync`; Produktion/Kubernetes `write-sync` | Sichtbarkeits-/Durchsatzstrategie nach Transaktionen. |

## Generative LLMs und Analyse

`LOCAL_ONNX` ist nur lokale Semantik, kein generatives Chatmodell. Ohne expliziten Anbieter erfolgt Autoerkennung in der Reihenfolge Gemini, OpenAI, DeepSeek, Qwen, Llama, Mistral, `CUSTOM_OPENAI`.

| Variable | Property / Gültigkeit | Standard | Bedeutung |
|---|---|---|---|
| `LLM_PROVIDER` | `llm.provider` | leer | Anbieter oder Autoerkennung. |
| `LLM_MOCK` | `llm.mock` | `false` | Deterministische CI-/Screenshot-Daten, nicht für echte Entscheidungen. |
| `GEMINI_API_KEY` | `gemini.api.key` | leer | Gemini-Zugang. |
| `OPENAI_API_KEY` | `openai.api.key` | leer | OpenAI-Zugang. |
| `DEEPSEEK_API_KEY` | `deepseek.api.key` | leer | DeepSeek-Zugang. |
| `DASHSCOPE_API_KEY` | `qwen.api.key` | leer | Qwen/DashScope-Zugang. |
| `LLAMA_API_KEY` | `llama.api.key` | leer | Llama-Zugang. |
| `MISTRAL_API_KEY` | `mistral.api.key` | leer | Mistral-Zugang. |
| `CUSTOM_LLM_URL` | `custom.llm.url` | leer | Vollständige Chat-Completions-URL. Geführtes Helm-/Native-Setup verlangt HTTPS außer bei exaktem Loopback-HTTP; keine Zugangsdaten, Query, Fragmente oder Leerzeichen in der URL. |
| `CUSTOM_LLM_MODEL` | `custom.llm.model` | leer | Erforderliche Modellkennung für `CUSTOM_OPENAI`. |
| `CUSTOM_LLM_API_KEY` | `custom.llm.api.key` | leer | Optionaler Bearer-Token; leer sendet keinen Authorization-Header. |
| `CUSTOM_LLM_CONTEXT_WINDOW_TOKENS` | `custom.llm.context-window-tokens` | `0` | Vom Betreiber konfigurierte Kontextkapazität des Modells, 0–1000000000 Tokens; null bedeutet unbekannt. Eine bekannte Kapazität muss das Ausgabelimit übersteigen. Die Eingangsprüfung nutzt eine Schätzung, keine Tokenizer-Zählung. |
| `CUSTOM_LLM_MAX_OUTPUT_TOKENS` | `custom.llm.max-output-tokens` | `4096` | Ausgabelimit, 1–1000000 Tokens; wird bei bekannter Kontextkapazität reserviert und bei entsprechend markierten Completion-Anfragen als Obergrenze gesendet. |
| `CUSTOM_LLM_STRUCTURED_OUTPUT_ENABLED` | `custom.llm.structured-output-enabled` | `true` | Sendet bei entsprechend markierten Custom-Completion-Anfragen, einschließlich Beziehungssuche, ein JSON-Schema. Für Endpunkte ohne Schema-Unterstützung deaktivieren. |
| `TAXONOMY_LLM_RPM` | Git-Einstellung `taxonomy.llm.rpm` | `5` | Ausgehende Requests je Anbieter und Minute. |
| `TAXONOMY_LLM_TIMEOUT_SECONDS` | Git-Einstellung `taxonomy.llm.timeout-seconds` | `30` | Timeout eines LLM-Aufrufs. |
| `TAXONOMY_ANALYSIS_MIN_SCORE` | Git-Einstellung `taxonomy.analysis.min-score` | `70` | Mindestwert 0–100 für gewöhnliche Architektursichten. |
| `TAXONOMY_ANALYSIS_REASON_LENGTH` | Git-Einstellung `taxonomy.analysis.reason-length`; Laufzeitschlüssel `analysis.reason-length` | `standard` | Begründungsumfang für neue Analysen: `short` (ein Satz), `standard` (ein bis zwei Sätze), `detailed` (drei bis fünf gehaltvolle Sätze). Angenommene Läufe behalten ihre Auswahl. |
| `TAXONOMY_ANALYSIS_PRODUCT_BATCH_SIZE` | `taxonomy.analysis.product.batch-size` | `10` | Zahl konkreter Information Products je unabhängiger Eignungsanfrage (1–10); vor der Batchbildung wird deterministisch sortiert. Höhere Werte stoppen den Start fehlersicher. |
| `TAXONOMY_ANALYSIS_PRODUCT_MIN_SCORE` | `taxonomy.analysis.product.min-score` | `50` | Unabhängige Eignungsschwelle 0–100 für konkrete Produkte. Niedrigere Werte werden zu expliziten Nullen und können eine strukturierte Produktabdeckungslücke erzeugen. |
| `TAXONOMY_RATE_LIMIT_PER_MINUTE` | Git-Einstellung `taxonomy.rate-limit.per-minute` | `10` | Zugelassene LLM-Aufrufe je stabiler authentifizierter Identität und Minute; genau `0` deaktiviert, negative Werte wirken fehlersicher als `1`. |

Das eingehende Kontingent wird nach der Autorisierung geprüft. Verifizierte lokale und STABLE-Keycloak-Anmeldungen teilen ein Kontingent je stabiler Principal-ID. Im LEGACY-Modus teilen Keycloak-Browser- und Bearer-Anmeldungen das unveränderliche Paar `iss`/`sub`. Forwarding-Header und Peer-Adressen sind keine Kontingentidentitäten; abgewiesene Aufrufe erzeugen keinen Zustand. Die begrenzten In-Memory-Zähler laufen bei Inaktivität ab und liefern HTTP `429` mit `Retry-After` und `Cache-Control: no-store`. Sie gelten je Anwendungsinstanz; für ein clusterweites Budget bei mehreren Replikaten ist deshalb ein verteilter äußerer Begrenzer erforderlich. Der gleiche Pfadvertrag gilt am Root-Kontext und unter einem Präfix wie `/taxonomy`.

## Zulassung von Mehrbenutzer-Analysen

Diese Werte sind Server-Startparameter, keine im Repository gespeicherten
Preferences. Ausführungsplätze und Warteplätze sind getrennt; wartende Vorgänge
haben den Status `QUEUED`, nicht `RUNNING`. Die HTTP-Grenzen gelten **je
konfiguriertem Provider**, nicht als gemeinsames globales Kontingent aller
Provider. Jeder physische Wiederholungsversuch wird mitgezählt. Alle Grenzen
sind **prozesslokal**, nicht clusterweit über mehrere Rancher-Pods verteilt.

| Variable | Spring-Eigenschaft / Geltungsbereich | Standard | Bedeutung |
|---|---|---|---|
| `TAXONOMY_ANALYSIS_MAX_CONCURRENT_JOBS` | `taxonomy.analysis.max-concurrent-jobs` | `4` | Gleichzeitig ausgeführte Vollanalysen über die gemeinsame Registry; 1–64. |
| `TAXONOMY_ANALYSIS_QUEUE_CAPACITY` | `taxonomy.analysis.queue-capacity` | `16` | Live-Warteplätze unabhängig von den Ausführungsplätzen; 1–10000. Nicht die gesamte persistierte Portfolio-Warteschlange. |
| `TAXONOMY_ANALYSIS_MAX_CONCURRENT_JOBS_PER_USER` | `taxonomy.analysis.max-concurrent-jobs-per-user` | `min(2, globale Ausführungsgrenze)`; Profil: `2` | Gleichzeitige Analysen je Benutzername; mindestens 1 und höchstens die globale Ausführungsgrenze. |
| `TAXONOMY_ANALYSIS_QUEUE_CAPACITY_PER_USER` | `taxonomy.analysis.queue-capacity-per-user` | `min(8, globale Wartekapazität)`; Profil: `8` | Live-Warteplätze je Benutzername; mindestens 1 und höchstens die globale Wartekapazität. |
| `TAXONOMY_ANALYSIS_MAXIMUM_QUEUE_WAIT_SECONDS` | `taxonomy.analysis.maximum-queue-wait-seconds` | `1800` | Maximale Wartezeit bei der Live-Zulassung in Sekunden; 1–86400. Die bestehende Laufzeitgrenze kann einen Vorgang früher stoppen. |
| `TAXONOMY_LLM_MAX_CONCURRENT_REQUESTS` | `taxonomy.llm.max-concurrent-requests` | `4` | Gleichzeitige physische HTTP-Anfragen je Provider; 1–64. Unabhängig von Requests pro Minute. |
| `TAXONOMY_LLM_REQUEST_QUEUE_CAPACITY` | `taxonomy.llm.request-queue-capacity` | `64` | Wartende physische HTTP-Versuche je Provider; 1–10000. Gilt auch für interaktive Aufrufe und nicht nur für Vollanalysen. |
| `TAXONOMY_LLM_MAXIMUM_QUEUE_WAIT_SECONDS` | `taxonomy.llm.maximum-queue-wait-seconds` | `120` | Maximale Wartezeit auf die Provider-Zulassung in Sekunden; 1–86400. Nicht der Timeout für die HTTP-Antwort. |

Das optionale Profil `multiuser-analysis` enthält ausdrückliche Aliase für diese
Variablen und erhöht den Portfolio-Worker-Standard von `1` auf `4`. Das Profil zu
den bestehenden Speicher- und Sicherheitsprofilen hinzufügen, nicht an deren
Stelle setzen. Ohne dieses Profil berechnet die Registry die benutzerbezogenen
Standardwerte aus den globalen Grenzen; mit dem Profil sind sie fest `2` und `8`.
Bei niedrigeren globalen Grenzen daher auch die benutzerbezogenen Werte senken.
Ungültige Kombinationen stoppen den Start, statt die Begrenzung zu deaktivieren.
Providerbezogene Eigenschaften überschreiben diese Vorgaben über
`taxonomy.llm.providers.<provider-kleinbuchstaben>.<eigenschaftssuffix>`, etwa
`taxonomy.llm.providers.custom_openai.max-concurrent-requests=2`.

[Mehrbenutzer-Analyse](MULTIUSER_ANALYSIS.md) beschreibt Abbruch, Warteanzeige,
bestehende Executor-Warteschlangen und die Grenze einer ausführenden Instanz.

## Anforderungsbezogene Beziehungssuche

Diese Phase ist standardmäßig aktiv und nutzt den ausgewählten generativen
Provider. Nur ein ausdrücklicher `false`-Override verwendet die bisherige
Score-Ableitung; Fehler lösen keinen automatischen Rückfall aus. Administratoren
ändern die fünf Budgeteinstellungen unter **Einstellungen (⚙) → Servereinstellungen →
Relationssuche** ohne Neustart. Die Umgebung liefert die Standardwerte;
gespeicherte Preferences-Werte haben Vorrang. Ältere Preferences ohne diese
Schlüssel erhalten die Deployment-Standards, ohne allein durch das Lesen einen
Commit zu erzeugen. Aktivierung, Tiefe, Batch- und Promptgrenzen bleiben
Startparameter. Die Budgets betreffen logische Prüfversuche
dieser Phase (Beitragsextraktion, Navigation und Verifikation), nicht die vorherige
Kategoriebewertung, physische HTTP-Wiederholungen oder kumulierte Rechnungstokens.
Erreichte Grenzen erhalten fertige Belege und kennzeichnen unerledigte Arbeit;
sie sind kein Nachweis, dass keine Beziehung existiert.
Gespeicherte Antworten werden ohne erneuten Budgetverbrauch wiederverwendet.
Neue Durchläufe verwenden die aktuellen Laufzeitgrenzen, auch nach einer
Budgeterhöhung für gespeicherte Arbeit. Das verbleibende Gesamtbudget dieser
Suche begrenzt das Startbudget. Automatisches Fortsetzen kann es im selben Vorgang
erweitern und weitere Quellen-/Arbeitsabschnitte bis zur kumulativen Grenze aufnehmen.
Dafür ist keine weitere Browseranfrage je Abschnitt erforderlich.

| Variable | Spring-Eigenschaft / Geltungsbereich | Standard | Bedeutung |
|---|---|---|---|
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_ENABLED` | `taxonomy.analysis.relations.hierarchical.enabled` | `true` | Aktiviert anforderungsbezogene Beziehungssuche statt reiner Score-Ableitung. Originalanforderung und aktive Architektur werden nicht automatisch übernommen oder überschrieben. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_MAX_CALLS` | `taxonomy.analysis.relations.hierarchical.max-calls`; Laufzeitschlüssel `analysis.relations.max-calls` | `256` | Startbudget für neue Modellprüfversuche, 0–10000. Automatisches Fortsetzen kann es bis zum verbleibenden Gesamtbudget erweitern. Gespeicherte Antworten verbrauchen es nicht. Null erlaubt keine neuen Prüfungen und lässt Arbeit ausdrücklich unbewertet. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_MAX_TOTAL_CALLS` | `taxonomy.analysis.relations.hierarchical.max-total-calls`; Laufzeitschlüssel `analysis.relations.max-total-calls` | `4096` | Kumulative Obergrenze neuer Relationsprüfversuche einer gespeicherten Suche über automatisches und manuelles Fortsetzen hinweg, 0–10000. Jeder Durchlauf wird durch das verbleibende Gesamtbudget begrenzt. Nach einer Erhöhung kann gespeicherte Arbeit ohne Wiederholung erfolgreicher Antworten fortgesetzt werden. Null erlaubt keine neuen Prüfungen. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_AUTO_CONTINUE` | `taxonomy.analysis.relations.hierarchical.auto-continue`; Laufzeitschlüssel `analysis.relations.auto-continue` | `true` | Erweitert das Startbudget und nimmt weitere Quellen-/Arbeitsabschnitte im selben Vorgang auf, solange Gesamtbudget bleibt. Offene fachliche Fragen behalten ihren ausdrücklichen Entscheidungsweg. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_MAX_DEPTH` | `taxonomy.analysis.relations.hierarchical.max-depth` | `8` | Maximale Navigationstiefe, 0–100. Ein dadurch begrenzter Zweig bleibt unerledigt statt als irrelevant zu gelten. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_BATCH_SIZE` | `taxonomy.analysis.relations.hierarchical.batch-size` | automatisch: Custom `3`, sonst `10` | Maximale Kandidatenzahl je zusammengehöriger Gruppe, 1–100. Die Promptgröße kann die Gruppe weiter verkleinern. Kein Aufrufbudget für den gesamten Lauf. |
| `TAXONOMY_RELATION_BATCH_SIZE` | Ersatz für `taxonomy.analysis.relations.hierarchical.batch-size` | automatisch | Kurzer Alias, wenn die hierarchische Batchgröße nicht gesetzt ist; dieselben Grenzen und Anbieterstandards gelten. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_MAX_PROMPT_CHARACTERS` | `taxonomy.analysis.relations.hierarchical.max-prompt-characters` | automatisch: Custom `16000`, sonst `120000` | Packungsgrenze für Prompt und Schema, 1–120000 Zeichen. Die niedrigere Eingangsgrenze des gewählten Modells gilt zusätzlich. Beschreibungen bleiben vollständig; übergroße Kandidaten bleiben unbewertet. |
| `TAXONOMY_RELATION_MAX_PROMPT_CHARACTERS` | Ersatz für `taxonomy.analysis.relations.hierarchical.max-prompt-characters` | automatisch | Kurzer Alias, wenn die hierarchische Promptgrenze nicht gesetzt ist; dieselben Grenzen und Anbieterstandards gelten. |
| `TAXONOMY_RELATION_REVIEWED_SOURCE_QUOTES` | `taxonomy.analysis.relations.reviewed-source-quotes` | `false` | Aktiviert für neue Kandidatenanalysen die abschnittsbezogene Zitatprüfung. Bei kleinen Modellen verhindert sie die Übernahme fachfremder Zitate ohne passenden Kataloghinweis oder passende Bausteinrolle. Rein sinngemäße Treffer können zur Prüfung offenbleiben. Gespeicherte Analysen behalten ihre bisherige Einstellung. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_MAX_WORK_ITEMS` | `taxonomy.analysis.relations.hierarchical.max-work-items`; Laufzeitschlüssel `analysis.relations.max-work-items` | `4096` | Maximale neue Navigations-/Verifikationsaufgaben je Abschnitt, 1–100000. Automatisches Fortsetzen kann weitere Abschnitte aufnehmen. Gespeicherte Antworten verbrauchen dieses Limit nicht; offene Arbeit kann fortgesetzt werden. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_MAX_SOURCES` | `taxonomy.analysis.relations.hierarchical.max-sources`; Laufzeitschlüssel `analysis.relations.max-sources` | `128` | Maximale neue Quellbeiträge je Abschnitt, 1–256. Automatisches Fortsetzen kann weitere Abschnitte aufnehmen. Alle geeigneten Quellen bleiben im Prüfplan; Fortsetzen verwendet gespeicherte Antworten erneut und bearbeitet offene Quellen. |

## LLM Record/Replay

Produktiv normalerweise vollständig deaktiviert lassen.

| Variable | Property / Gültigkeit | Standard | Bedeutung |
|---|---|---|---|
| `LLM_RECORD` | `llm.record` | `false` | Zeichnet Live-Antworten auf. |
| `LLM_REPLAY` | `llm.replay` | `false` | Spielt anhand des Prompt-Hashes auf. |
| `LLM_REPLAY_FALLBACK` | `llm.replay.fallback` | `error` | Nur `live` erlaubt bei fehlender Aufnahme einen echten Aufruf. |
| `LLM_PRUNE` | `llm.prune` | `false` | Markiert nicht benutzte Manifest-Einträge als veraltet. |
| `LLM_PRUNE_DELETE` | `llm.prune.delete` | `false` | Löscht veraltete Aufzeichnungen. |
| `LLM_RECORDINGS_DIR` | `llm.recordings.dir` | automatisch erkannt | Explizites Aufnahmeverzeichnis; Manifest ist veränderlich. |

## Lokale Embeddings

| Variable | Property / Gültigkeit | Standard | Bedeutung |
|---|---|---|---|
| `TAXONOMY_EMBEDDING_ENABLED` | `embedding.enabled` | `false` | Aktiviert lokale Vektoren und semantische Suche. |
| `TAXONOMY_EMBEDDING_MODEL_PROFILE` | `embedding.model.profile` | `MULTILINGUAL_MINILM_L12` | Wählt Modellidentität, Pooling, Tokenlimit und Standard-Abfragepräfix. `BGE_SMALL_EN` erhält den bisherigen englischen Modellvertrag. |
| `TAXONOMY_EMBEDDING_MODEL_DIR` | `embedding.model.dir` | leer | Eingehängtes vorab geladenes Modell. |
| `TAXONOMY_PREVIEW_VECTOR_DIRECTORY` | `embedding.preview.cache-directory` | leer | Optionales Verzeichnis für vorbereitete Katalogvektoren der Vorschau. Ein beschreibbares persistentes Volume ermöglicht die Wiederverwendung nach Pod-Neustarts. Die beiden Cache-Dateien enthalten ausschließlich abgeleitete Katalogdaten. Verwenden Sie ein Verzeichnis außerhalb des Modellverzeichnisses. |
| `TAXONOMY_EMBEDDING_MODEL_NAME` | `embedding.model.name` | leer | Leer verwendet die gepinnte URL des Profils. Eine explizite entfernte Referenz oder ein lokaler Pfad wird ohne Modellverzeichnis verwendet. |
| `TAXONOMY_EMBEDDING_QUERY_PREFIX` | `embedding.query.prefix` | nicht gesetzt; Profilstandard | Nicht gesetzt verwendet das Profilpräfix (keines bei multilingualem MiniLM; englisches Suchpräfix bei BGE). Ein explizit leerer Wert deaktiviert das Präfix. |
| `TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD` | `embedding.allow-download` | `false` | Erlaubt Laufzeitdownload; Egress muss ebenfalls passen. |
| `TAXONOMY_EMBEDDING_INDEX_LOADER_THREADS` | `embedding.index.loader-threads` | `2`, mindestens `1` | Ladethreads der Mass-Indexing-Phasen. |
| `TAXONOMY_EMBEDDING_INDEX_BATCH_SIZE` | `embedding.index.batch-size` | `16`, mindestens `1` | Entitäten je Indexierungsbatch. |

Das mehrsprachige Standardprofil verwendet 384 Dimensionen, Mean-Pooling, Einheitsnormalisierung, ein Limit von 128 Tokens und kein Abfrage- oder Dokumentpräfix. `BGE_SMALL_EN` behält CLS-Pooling, 512 Tokens und das englische Abfragepräfix. `LOCAL_ONNX` allein aktiviert keine Embeddings. Ein passendes eingehängtes Modellpaket wird gemäß der [gepinnten Modellbereitstellung](../testing/multilingual-model-provisioning.md) vorbereitet; standardmäßig erfolgen keine Laufzeitdownloads. Bei einem Profilwechsel müssen der semantische Index neu aufgebaut und zwischengespeicherte Vektoren verworfen werden: Gleiche Dimensionen machen Vektoren verschiedener Modelle nicht vergleichbar.

## Copilot und Autopilot

Der historische Variablenname `TAXONOMY_AI_AUTOPILOT_MAX_ARCHITECTURE_NODES` bleibt unverändert. Die Property `taxonomy.ai.max-architecture-nodes` gilt sowohl für den manuellen Copilot als auch für den Autopiloten. Zusätzlich begrenzt `TAXONOMY_LIMITS_MAX_ARCHITECTURE_NODES` jede Portfolioanalyse; wirksam ist der kleinere Wert.

Profile: `STANDARD`, `FULL`, `EXHAUSTIVE`. Prüfdurchläufe: 1–3, bei `EXHAUSTIVE` mindestens 2. Durchläufe einer Operation laufen nacheinander; Koordinatorparallelität betrifft verschiedene Operationen.

| Variable | Property / Gültigkeit | Standard | Bedeutung |
|---|---|---|---|
| `TAXONOMY_AI_COST_POLICY` | `taxonomy.ai.cost-policy` | `METERED` | Autopilot verlangt ausdrücklich `UNMETERED`; manueller Copilot nicht. |
| `TAXONOMY_AI_COPILOT_PROFILE` | `taxonomy.ai.copilot.profile` | `FULL` | Standard des manuellen Copiloten. |
| `TAXONOMY_AI_AUTOPILOT_PROFILE` | `taxonomy.ai.autopilot.profile` | `EXHAUSTIVE` | Standard des Autopiloten. |
| `TAXONOMY_AI_COPILOT_VERIFICATION_PASSES` | `taxonomy.ai.copilot.verification-passes` | `1` | Manueller Standard, gültig 1–3. |
| `TAXONOMY_AI_AUTOPILOT_VERIFICATION_PASSES` | `taxonomy.ai.autopilot.verification-passes` | `2` | Autopilot-Standard, gültig 1–3. |
| `TAXONOMY_AI_AUTOPILOT_MAX_ARCHITECTURE_NODES` | `taxonomy.ai.max-architecture-nodes` | `50`, mindestens `1` | Betreiberobergrenze für Architekturknoten des manuellen Copiloten und Autopiloten; höhere Werte vergrößern Lauf, Snapshot und Diagramm, nicht die Projekt-Batchgröße. |
| `TAXONOMY_AI_AUTOPILOT_ENABLED` | `taxonomy.ai.autopilot.enabled` | `false` | Ausdrückliche Freigabe unbeaufsichtigter Läufe. |
| `TAXONOMY_AI_AUTOPILOT_ON_REQUIREMENT_SAVE` | `taxonomy.ai.autopilot.on-requirement-save` | `true` | Start nach neuer Anforderungsversion, sofern Autopilot vollständig bereit ist. |
| `TAXONOMY_AI_AUTOPILOT_PROVIDER` | `taxonomy.ai.autopilot.provider` | leer | Expliziter, vollständig konfigurierter Anbieter unbeaufsichtigter Arbeit. |
| `TAXONOMY_AI_AUTOPILOT_PROPOSE_SOLUTIONS` | `taxonomy.ai.autopilot.propose-solutions` | `true` | Erzeugt bei Nicht-`STANDARD` `PROPOSED`-Lösungen. |
| `TAXONOMY_AI_AUTOPILOT_PROPOSE_PRODUCTS` | `taxonomy.ai.autopilot.propose-products` | `true` | Erzeugt bei Nicht-`STANDARD` `CANDIDATE`-Produkte. |
| `TAXONOMY_AI_AUTOPILOT_MAX_PROJECT_REQUIREMENTS` | `taxonomy.ai.autopilot.max-project-requirements` | `50`, gültig 1–500 | Projektweite Batchgrenze; Überschreitungen werden abgewiesen. |
| `TAXONOMY_AI_PRODUCT_PROPOSALS_MINIMUM_COVERAGE` | `taxonomy.ai.product-proposals.minimum-coverage` | `25`, 0–100 | Mindestabdeckung für deterministische Produktvorschläge. |
| `TAXONOMY_AI_PRODUCT_PROPOSALS_MINIMUM_CONFIDENCE` | `taxonomy.ai.product-proposals.minimum-confidence` | `0.25`, 0–1 | Mindestanteil abgedeckter bestätigter Lösungsknoten. |
| `TAXONOMY_AI_MAXIMUM_RUNTIME_SECONDS` | `taxonomy.ai.maximum-runtime-seconds` | `1800`, mindestens wirksam `60` | Koordinator-Wartezeit; persistierte Jobs bleiben wiederaufnehmbar. |
| `TAXONOMY_AI_COORDINATOR_MAX_CONCURRENT_OPERATIONS` | `taxonomy.ai.coordinator.max-concurrent-operations` | `4`, gültig 1–64 | Parallel koordinierte Operationen, nicht Durchläufe einer Operation. |
| `TAXONOMY_AI_COORDINATOR_QUEUE_CAPACITY` | `taxonomy.ai.coordinator.queue-capacity` | `100`, gültig 1–10000 | In-Memory-Koordinatorqueue. |

Wirksame Richtlinie: `GET /api/ai-automation`. Verbindliche Zuordnungen, Zuständigkeiten, Produkte, Beschaffung und Branch-Merge bleiben menschliche Entscheidungen.

## Portfolio und Arbeitszustand

| Variable | Property / Gültigkeit | Standard | Bedeutung |
|---|---|---|---|
| `TAXONOMY_ANALYSIS_DRAFT_MAX_CHARACTERS` | `taxonomy.analysis-draft.max-characters` | `2000000`, mindestens `10000` | Maximale serialisierte JSON-Zeichen eines branchgebundenen Analyseentwurfs. |
| `TAXONOMY_CONTEXT_MAX_HISTORY` | `taxonomy.context.max-history` | `50` | Navigationseinträge je aktivem Arbeitsbereich. |
| `TAXONOMY_PORTFOLIO_MAX_IMPORT_REQUIREMENTS` | `taxonomy.portfolio.max-import-requirements` | `100`, mindestens `1` | Anforderungen je geprüftem Import. |
| `TAXONOMY_PORTFOLIO_MAX_IMPORT_CHARACTERS` | `taxonomy.portfolio.max-import-characters` | `500000`, mindestens `1` | Gesamttext je geprüftem Import. |
| `TAXONOMY_PORTFOLIO_MAX_ANALYSIS_BATCH` | `taxonomy.portfolio.max-analysis-batch` | `100`, mindestens `1` | Anforderungen je persistiertem Analysejob. |
| `TAXONOMY_PORTFOLIO_ANALYSIS_CLAIM_TIMEOUT_SECONDS` | `taxonomy.portfolio.analysis-claim-timeout-seconds` | `900`, mindestens `60` | Frist bis zur Claim-Wiederherstellung. |
| `TAXONOMY_PORTFOLIO_ANALYSIS_WORKER_CONCURRENCY` | `taxonomy.portfolio.analysis-worker-concurrency` | `1`, mindestens `1` | Parallele Portfolio-Worker; das optionale Profil `multiuser-analysis` verwendet standardmäßig `4`. Provider-Kontingente und gemeinsame Live-Zulassungsgrenzen gelten weiterhin. |
| `TAXONOMY_PORTFOLIO_ANALYSIS_WORKER_QUEUE_CAPACITY` | `taxonomy.portfolio.analysis-worker-queue-capacity` | `100`, mindestens `0` | In-Memory-Dispatch-Queue; Jobs bleiben persistiert. |
| `TAXONOMY_PORTFOLIO_ANALYSIS_WORKER_SHUTDOWN_SECONDS` | `taxonomy.portfolio.analysis-worker-shutdown-seconds` | `30`, mindestens `0` | Worker-Auslaufzeit. |
| `TAXONOMY_PORTFOLIO_SNAPSHOT_STALE_AFTER_DAYS` | `taxonomy.portfolio.snapshot-stale-after-days` | `30`, mindestens `1` | Altersgrenze der Stale-Snapshot-Metrik. |
| `TAXONOMY_PORTFOLIO_SNAPSHOT_PACKED_WRITES` | `taxonomy.portfolio.snapshot.packed-writes` | `false` | Erlaubt das kompakte v1-Format für geeignete neue Analyse-Snapshots. Erst aktivieren, wenn alle Leser derselben Datenbank aktualisiert wurden. Siehe [Einführung und Rücknahme](PROJECT_PORTFOLIO_OPERATIONS.md#einführung-und-rücknahme-des-kompakten-snapshot-formats). |

## Analyse per E-Mail

Die [Einrichtung des E-Mail-Eingangs](MAIL_ANALYSIS.md) enthält die Postfach-, SMTP- und Versandkonfiguration.

| Variable | Property / Gültigkeit | Standard | Bedeutung |
|---|---|---|---|
| `TAXONOMY_MAIL_ENABLED` | `taxonomy.mail.enabled` | `false` | Aktiviert E-Mail-Eingang, Auftragsverarbeitung und Live-Status. |
| `TAXONOMY_MAIL_IMAP_POLL_ENABLED` | `taxonomy.mail.imap.poll-enabled` | `true` | Aktiviert den Postfacheingang. Er nutzt IMAP IDLE bei verfügbaren Serverbenachrichtigungen und andernfalls das Abfrageintervall. |
| `TAXONOMY_MAIL_QUEUE_DIRECTORY` | `taxonomy.mail.queue.directory` | `./data/mail-analysis` | Dauerhaftes Verzeichnis eines einzelnen Koordinators. |
| `TAXONOMY_MAIL_QUEUE_CAPACITY` | `taxonomy.mail.queue.capacity` | `16` | Höchstzahl wartender Aufträge. Für den Versand gilt eine eigene Obergrenze in gleicher Höhe, mindestens eins. Ist sie erreicht, behalten bestätigte Aufträge ihren Warteplatz, bis Ergebnisse versandt wurden oder ablaufen. |
| `TAXONOMY_MAIL_QUEUE_RETENTION` | `taxonomy.mail.queue.retention` | `PT48H` | Aufbewahrung abgeschlossener Statusinformationen und maximale Dauer erneuter Versandversuche. |
| `TAXONOMY_MAIL_QUEUE_LANGUAGE` | `taxonomy.mail.queue.language` | `de` | Sprache der Analyse und Dokumente. |
| `TAXONOMY_MAIL_QUEUE_MAX_RESULT_BYTES` | `taxonomy.mail.queue.max-result-bytes` | `15000000` | Grenze für die Gesamtgröße exportierter Rohdateien pro Auftrag. |
| `TAXONOMY_REPORTING_VISIO_PDF_ENABLED` | `taxonomy.reporting.visio-pdf.enabled` | `false` | Entscheidungsbaum-PDF über LibreOffice aktivieren. |

## Sicherheit und Keycloak

`ADMIN_PASSWORD` schützt zusätzliche Actuator-/Legacy-Token-Prüfungen. `TAXONOMY_ADMIN_PASSWORD` initialisiert das lokale Konto `admin`. Ohne diesen Wert schreibt ein Nicht-Produktionsstart ein einmaliges zufälliges Startpasswort in eine eigentümergeschützte temporäre Datei und protokolliert nur deren Pfad; die lokale Anmeldung im Produktionsprofil verlangt mindestens 16 Zeichen. Im Produktionsprofil mit Keycloak werden die OIDC-Zugangsdaten geprüft.

| Variable | Property / Gültigkeit | Standard | Bedeutung |
|---|---|---|---|
| `ADMIN_PASSWORD` | `admin.token` | leer | Optionaler `X-Admin-Token`/Bearer für sensible Zusatzprüfungen; ersetzt keine rollenbasierte Anmeldung. |
| `TAXONOMY_ADMIN_PASSWORD` | `taxonomy.admin-password` | erforderlich bei lokaler Anmeldung im Produktionsprofil | Initiales lokales Administratorpasswort. Ein leerer Nicht-Produktionswert schreibt ein einmaliges zufälliges Passwort in eine eigentümergeschützte temporäre Datei; protokolliert wird nur ihr Pfad. |
| `TAXONOMY_BEARER_MAX_TOKEN_LENGTH` | `taxonomy.security.bearer.max-token-length` | `8192` | Maximale Länge eines Bearer-Tokens in Zeichen für die Keycloak-API-Authentifizierung. Längere Tokens werden vor der Prüfung durch den Provider abgewiesen. |
| `TAXONOMY_LOGIN_RATE_LIMIT` | `taxonomy.security.login-rate-limit.enabled` | `true` | Login-Fehlversuchsbegrenzung. |
| `TAXONOMY_LOGIN_MAX_ATTEMPTS` | `taxonomy.security.login-rate-limit.max-attempts` | `5` | Fehlversuche bis zur Sperre. |
| `TAXONOMY_LOGIN_LOCKOUT_SECONDS` | `taxonomy.security.login-rate-limit.lockout-seconds` | `300` | Sperrdauer. |
| `TAXONOMY_REQUIRE_PASSWORD_CHANGE` | `taxonomy.security.require-password-change` | Basis `false`; Produktion `true` | Erzwingt Änderung temporärer lokaler Passwörter. |
| `TAXONOMY_SWAGGER_PUBLIC` | `taxonomy.security.swagger-public` | Basis `true`; Produktion/Kubernetes `false` | Öffentliche oder authentifizierte Swagger-Nutzung, falls SpringDoc aktiv ist. |
| `TAXONOMY_AUDIT_LOGGING` | `taxonomy.security.audit-logging` | Basis `false`; Produktion/Kubernetes `true` | Authentifizierungs-Audit. |
| `TAXONOMY_SECURITY_LOCAL_USERS_ENABLED` | `taxonomy.security.local-users-enabled` | Basis `true`; Keycloak `false` | Lokale Benutzer-/Rollendienste. |
| `TAXONOMY_SECURITY_CHANGE_PASSWORD_ENABLED` | `taxonomy.security.change-password-enabled` | Basis `true`; Keycloak `false` | Lokale Passwortänderung. |
| `TAXONOMY_DIRECT_WORD_ENABLED` | `taxonomy.document-templates.direct-word-enabled` | Basis `true`; Keycloak `false` | `ms-word:`-Links nur mit passender WebDAV-Authentifizierung. |
| `KEYCLOAK_CLIENT_ID` | OAuth2-Client / Resource-Server-Audience | `taxonomy-app` | OIDC-Browser-Client-ID und standardmäßig erforderliche API-Access-Token-Audience. Dieselbe Audience im Keycloak-Access-Token-Mapper konfigurieren. Für eine separate API-Audience `spring.security.oauth2.resourceserver.jwt.audiences` überschreiben. |
| `KEYCLOAK_CLIENT_SECRET` | OAuth2-Client | leer | Vertrauliches Client-Secret. |
| `KEYCLOAK_SWAGGER_CLIENT_ID` | `springdoc.swagger-ui.oauth.client-id` | `taxonomy-swagger` | Separater öffentlicher Client für Swagger Authorization Code mit PKCE; das Server-Client-Secret wird nicht an Swagger ausgeliefert. |
| `TAXONOMY_KEYCLOAK_SWAGGER_AUTHORIZATION_URL` | `taxonomy.keycloak.swagger.authorization-url` | Issuer + `/protocol/openid-connect/auth` | Öffentlicher OAuth-Autorisierungsendpunkt; für andere OIDC-Anbieter überschreibbar. |
| `TAXONOMY_KEYCLOAK_SWAGGER_TOKEN_URL` | `taxonomy.keycloak.swagger.token-url` | Issuer + `/protocol/openid-connect/token` | Öffentlicher Token-Endpunkt für die dokumentierten Authorization-Code- und Client-Credentials-Verfahren. |
| `KEYCLOAK_ISSUER_URI` | Client und Resource Server | lokale Realm-URL | Issuer für Discovery und Tokenprüfung. |
| `KEYCLOAK_JWK_SET_URI` | Resource Server | lokale Zertifikats-URL | Expliziter JWK-Endpunkt. |
| `KEYCLOAK_ADMIN_URL` | `taxonomy.keycloak.admin-console-url` | `http://localhost:8180` | Basis der Kontoverwaltungsweiterleitung. |
| `KEYCLOAK_REALM` | `taxonomy.keycloak.realm` | `taxonomy` | Realm der Kontoverwaltung. |
| `TAXONOMY_KEYCLOAK_PRINCIPAL_MODE` | `taxonomy.keycloak.principal-mode` | `LEGACY` | `LEGACY` erhält bisherige OIDC-Eigentumszuordnungen; `STABLE` aktiviert ausdrücklich Issuer/Subject-Identitäten und ist für portable Backups erforderlich. Bestehende Installationen müssen bis zur Umsetzung einer verifizierten Eigentümermigration in `LEGACY` bleiben; den Modus nach dem Anlegen von Daten nicht wechseln. |
| `TAXONOMY_KEYCLOAK_ROLE_CLAIM_PATH` | `taxonomy.keycloak.role-claim-path` | `realm_access.roles` | JWT-/OIDC-Pfad für die festen Rollen `ROLE_READER`, `ROLE_USER` (Analyst), `ROLE_ARCHITECT`, `ROLE_ADMIN`; kein konfigurierbares Präfix. Bearer-Aufrufe benötigen zusätzlich die Scopes der jeweiligen Operation. |

## DSL und externe Repositories

| Variable | Property / Gültigkeit | Standard | Bedeutung |
|---|---|---|---|
| `TAXONOMY_DSL_DEFAULT_BRANCH` | Git-Einstellung `taxonomy.dsl.default-branch` | `draft` | Initialer DSL-Branch. |
| `TAXONOMY_DSL_PROJECT_NAME` | Git-Einstellung `taxonomy.dsl.project-name` | `Taxonomy Architecture` | Name in DSL-/Exportmetadaten. |
| `TAXONOMY_DSL_AUTO_SAVE_INTERVAL` | Git-Einstellung `taxonomy.dsl.auto-save-interval` | `0` | Auto-Commit-Sekunden; `0` aus. |
| `TAXONOMY_DSL_REMOTE_URL` | Git-Einstellung `taxonomy.dsl.remote-url` | leer | Historisches DSL-Remote. |
| `TAXONOMY_DSL_REMOTE_TOKEN` | Git-Einstellung `taxonomy.dsl.remote-token` | leer | Token dieses Remotes. |
| `TAXONOMY_DSL_REMOTE_PUSH_ON_COMMIT` | Git-Einstellung `taxonomy.dsl.remote-push-on-commit` | `false` | Push nach jedem DSL-Commit. |
| `TAXONOMY_EXTERNAL_GIT_USERNAME` | direkte Deployment-Zugangsdaten | `oauth2` | Benutzername des administrativ konfigurierten kanonischen Remotes. |
| `TAXONOMY_EXTERNAL_GIT_TOKEN` | direkte Deployment-Zugangsdaten | leer | Write-only Fetch-/Push-Token, nicht persistiert. |
| `TAXONOMY_INTEGRATIONS_REMOTES` | `taxonomy.integrations.remotes` | leere Map | Administrativ konfigurierte OSLC-Endpunkte. Die strukturierte Map über YAML oder `SPRING_APPLICATION_JSON` konfigurieren; ein einzelner skalarer Umgebungswert beschreibt kein Profil. Jedes Profil bindet Repository, Organisation, Ursprung/Pfad und eine Umgebungsreferenz für Zugangsdaten. Siehe [Werkzeugintegrationen](../features/standards-interoperability-de.md). |
| `TAXONOMY_INVENTORY_PROFILES` | `taxonomy.inventory.profiles` | leere Map | Vom Betreiber freigegebene Inventarquellenprofile. Die strukturierte Map über YAML oder `SPRING_APPLICATION_JSON` konfigurieren; ein einzelner skalarer Umgebungswert beschreibt kein Profil. Jedes Profil bindet Repository, Organisation, berechtigte Identitäten, ausgewählte Quell-IDs, Projektionen, Lesebudgets und Umgebungsreferenzen für Zugangsdaten. Nur ausdrücklich ausgewählte und autorisierte Profile dürfen eine Quelle lesen; wiederhergestellte Nachweise aktivieren keine Zugriffsrechte. Siehe [Inventarvergleich (Englisch)](https://github.com/carstenartur/Taxonomy/blob/main/docs/features/inventory-comparison.md). |

## Eingabe-, Architektur- und Dokumentgrenzen

Die AI-Knotengrenze kann die allgemeine Portfolio-Grenze wirksam nicht überschreiten. Bytewerte sind binär.

| Variable | Property / Gültigkeit | Standard | Bedeutung |
|---|---|---|---|
| `TAXONOMY_LIMITS_MAX_BUSINESS_TEXT` | Git-Einstellung `taxonomy.limits.max-business-text` | `5000` | Zeichen einer gewöhnlichen Anforderung. |
| `TAXONOMY_LIMITS_MAX_ARCHITECTURE_NODES` | Git-Einstellung/Portfolio-Limit `taxonomy.limits.max-architecture-nodes` | `50` | Allgemeine Architekturknoten-Obergrenze. |
| `TAXONOMY_LIMITS_MAX_EXPORT_NODES` | Git-Einstellung `taxonomy.limits.max-export-nodes` | `200` | Knoten je begrenztem Export. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_UPLOAD_BYTES` | `taxonomy.limits.document.max-upload-bytes` | `52428800` (50 MiB) | Uploadgröße. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_PDF_PAGES` | `taxonomy.limits.document.max-pdf-pages` | `500` | Verarbeitete PDF-Seiten. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_EXTRACTED_CHARACTERS` | `taxonomy.limits.document.max-extracted-characters` | `1000000` | Behaltene extrahierte Zeichen. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_CANDIDATES` | `taxonomy.limits.document.max-candidates` | `2000` | Kandidaten-/Provenienzobjekte. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_LLM_CHARACTERS` | `taxonomy.limits.document.max-llm-characters` | `200000` | Zeichen für die LLM-Stufe. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_DOCX_ENTRY_BYTES` | `taxonomy.limits.document.max-docx-entry-bytes` | `67108864` (64 MiB) | Entpackte Größe eines DOCX-Eintrags. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_DOCX_TEXT_BYTES` | `taxonomy.limits.document.max-docx-text-bytes` | `134217728` (128 MiB) | Gesamte entpackte DOCX-Text-/XML-Größe. |
| `TAXONOMY_LIMITS_DOCUMENT_MIN_DOCX_INFLATE_RATIO` | `taxonomy.limits.document.min-docx-inflate-ratio` | `0.01` | Mindestkompressionsverhältnis des Zip-Bomb-Schutzes. |
| `TAXONOMY_DIAGRAM_POLICY` | Git-Einstellung `taxonomy.diagram.policy` | `defaultImpact` | `defaultImpact`, `leafOnly`, `clustering` oder `trace`. |

## Beispiele

Manueller Copilot:

```bash
LLM_PROVIDER=GEMINI
GEMINI_API_KEY=secret
TAXONOMY_AI_COPILOT_PROFILE=FULL
TAXONOMY_AI_AUTOPILOT_MAX_ARCHITECTURE_NODES=50
TAXONOMY_LIMITS_MAX_ARCHITECTURE_NODES=50
```

Ausdrücklich ungemessener eigener Autopilot-Endpunkt:

```bash
LLM_PROVIDER=CUSTOM_OPENAI
CUSTOM_LLM_URL=https://llm.example.internal/v1/chat/completions
CUSTOM_LLM_MODEL=architecture-model
TAXONOMY_AI_COST_POLICY=UNMETERED
TAXONOMY_AI_AUTOPILOT_ENABLED=true
TAXONOMY_AI_AUTOPILOT_PROVIDER=CUSTOM_OPENAI
```

Docker Compose reicht `.env` an den Anwendungscontainer weiter. Bei Helm gehören Nicht-Geheimnisse nach `config`, Zugangsdaten ins referenzierte Secret und zusätzliche Werte nach `extraEnv`.
Serverzertifikat und Hostname müssen von der Anwendung als vertrauenswürdig
geprüft werden können. Ein HTTP-Ziel in einem anderen Container oder Pod
besteht die geführte Helm-/Native-Prüfung nicht; HTTP ist dort nur für einen
ausdrücklich lokalen Loopback-Endpunkt zulässig.

## Dateibasierte lokale Analyse (`hsqldb-file`)

Mit `SPRING_PROFILES_ACTIVE=hsqldb-file` statt `hsqldb` verwenden sowohl HSQLDB
als auch Lucene Dateien. Anwendungs-DDL verwendet standardmäßig `update`; die
veröffentlichten JGit-Migrationen bleiben Eigentum der Bibliothek. Nicht mehrere
Datenbankprofile kombinieren.

| Umgebungsvariable | Standard | Bedeutung |
|---|---|---|
| `TAXONOMY_HSQLDB_FILE_PATH` | `./data/taxonomydb` | Beschreibbares Datenbank-Dateipräfix; in Containern ein dauerhaftes Volume verwenden. |
| `TAXONOMY_HSQLDB_CACHE_SIZE_KB` | `4096` | Cachebudget serialisierter Tabellendaten in KiB; keine Gesamtgrenze des JVM-Speichers. |
| `TAXONOMY_HSQLDB_CACHE_ROWS` | `10000` | Höchstzahl zwischengespeicherter Tabellenzeilen. |

`TAXONOMY_DATASOURCE_URL` kann weiterhin die ganze URL überschreiben. Standardmäßig
werden `CACHED`-Tabellen ohne verzögerte Log-Synchronisierung verwendet. Bestehende
`MEMORY`-Tabellen werden nicht automatisch konvertiert. Benötigte In-Memory-Daten
**vor dem Herunterfahren exportieren**; der Profilwechsel migriert sie nicht.
Vor Schema- oder Tabellentypänderungen persistente Daten sichern. Für aufzubewahrende
Daten niemals `TAXONOMY_DDL_AUTO=create` verwenden.

`TAXONOMY_SEARCH_DIRECTORY_TYPE` ist in diesem Profil standardmäßig `local-filesystem`,
`TAXONOMY_SEARCH_DIRECTORY_ROOT` ist `./data/lucene-index`. Dateispeicherung reduziert
die Heap-Belegung, garantiert aber nicht, dass jeder Speichermangel verhindert wird.

## Live analysis runtime / Laufzeit der Live-Analyse

| Environment variable | Spring property | Default |
|---|---|---|
| `TAXONOMY_ANALYSIS_RUNTIME_WARNING_PERCENT` | `taxonomy.analysis.runtime.warning-percent` | `80` |
| `TAXONOMY_ANALYSIS_RUNTIME_STOP_PERCENT` | `taxonomy.analysis.runtime.stop-percent` | `92` |
| `TAXONOMY_ANALYSIS_RUNTIME_MINIMUM_HEADROOM_MB` | `taxonomy.analysis.runtime.minimum-headroom-mb` | `16` |
| `TAXONOMY_ANALYSIS_RUNTIME_PRESSURE_SECONDS` | `taxonomy.analysis.runtime.pressure-seconds` | `5` |
| `TAXONOMY_ANALYSIS_RUNTIME_MAXIMUM_DURATION_SECONDS` | `taxonomy.analysis.runtime.maximum-duration-seconds` | `1800` |

Die Warnschwelle muss unter der Stoppschwelle liegen; diese darf höchstens 98 Prozent betragen. Mindestens 1 MiB Reserve, eine nichtnegative Drucktoleranz und eine positive Laufzeitgrenze sind erforderlich. Die Grenzen werden vor Aufrufen und während Ratenlimit- oder Wiederholungswartezeiten geprüft. Laufende HTTP-Aufrufe behalten ihr konfiguriertes Timeout. Eine Heap-Stichprobe garantiert weder Sicherheit für nativen Speicher noch für einzelne große Allokationen. Bereits abgeschlossene Bewertungen bleiben beim Stopp des nächsten Schritts erhalten. Die Live-Diagnose ist prozesslokal und strikt nach Benutzer, Workspace, Repository und Branch getrennt. Für Ausführungs- und Warteplätze gelten die oben beschriebenen konfigurierbaren Grenzen; abgeschlossene Läufe bleiben höchstens zehn Minuten verfügbar. Höchstens 32 Aufrufvorschauen und 8192 Bewertungseinträge werden gehalten. Prompt- und Antwortvorschauen sind jeweils auf 8192 Zeichen begrenzt und werden separat nachgeladen; ausgelassene Einträge werden gezählt. Dauerhafte Portfolio-Jobs und die semantische Historie bleiben davon getrennt und unverändert.

Artemis-Clusterläufe bewahren ihre Nutzdaten und bis zu 1.000 Fortschrittsereignisse ab der letzten dauerhaften Aktualisierung 30 Tage lang auf. Danach verbleibt die Laufidentität für weitere 90 Tage als Ablaufvermerk im ursprünglichen Geltungsbereich. Status, Ergebniswiederherstellung und erneute Einlieferung liefern in diesem Zeitraum HTTP 410 und `ANALYSIS_EXPIRED`. Der Koordinator verarbeitet pro Minute bis zu 64 Läufe. Der Vermerk enthält die ursprüngliche Quellenidentität, den Geltungsbereich, die Revision und die Aufbewahrungszeiten. Für gespeicherte Portfolio-Snapshots gilt deren eigener Lebenszyklus.

Die lokale Ausführungsbindung des wiederaufnehmbaren Bewertungsjournals gilt ab der jeweiligen Aufnahme für die konfigurierte maximale Analyselaufzeit zuzüglich fünf Minuten Abschlussreserve. Mit dem Standardwert von 1800 Sekunden bleibt die Bindung 35 Minuten gültig; bei einer längeren oder kürzeren konfigurierten Analysezeit folgt sie dieser Einstellung. Kontrollpunkte verlängern die feste Frist nicht. Ablauf, Abbruch und ein neuer Claim-Token sperren weiterhin Arbeit aus einer überholten Ausführung; ein unsicherer Provideraufruf wird nicht automatisch wiederholt.

### Laufzeit der Streaming-Verbindung

Die bisherige SSE-Verbindung hat kein separates Servlet-Zeitlimit. Die konfigurierte Analyselaufzeit beginnt mit der Reservierung und schließt die Wartezeit in der Executor-Warteschlange ein. Im lokalen Modus bricht ein Verbindungsabbruch weiterhin den Worker ab. Im Artemis-Modus endet nach dauerhafter Aufnahme nur die Beobachtung; abgebrochen wird über den expliziten Operationsendpunkt. Die HTTP-Zeitlimits der Provider bleiben unverändert. Nach einem Proxy-Verbindungsabbruch kann der gespeicherte Lauf wieder geöffnet werden, ohne eine neue Analyse zu starten.

## Clustered analysis transport (opt-in) / Verteilte Analyse (optional)

| Environment variable | Spring property | Default | Beschreibung |
|---|---|---|---|
| `TAXONOMY_ANALYSIS_RUNTIME_ROLE` | `taxonomy.analysis.runtime-role` | `all` | `all` kombiniert Web und Worker; `coordinator` bedient Web und koordiniert dauerhafte Aufgaben; `worker` konsumiert konfigurierte Roots ohne globale Kataloginitialisierung. Getrennte Rollen benötigen Artemis. |
| `TAXONOMY_ANALYSIS_TRANSPORT_MODE` | `taxonomy.analysis.transport.mode` | `local` | `local` führt die Analyse im Prozess aus (Standard, kein Broker). `artemis` aktiviert den externen Apache-Artemis-Aufgabentransport. Jeder andere Wert bricht den Start ab. |
| `TAXONOMY_ANALYSIS_PROVIDER_PERMITS_ENABLED` | `taxonomy.analysis.provider-permits.enabled` | `false` | Aktiviert clusterweite Parallelitäts-Permits für physische Provider-Anfragen. Erfordert den Modus `artemis`, explizite Provider-Gruppenzuordnungen und provisionierte Permit-Queues. |
| `TAXONOMY_ANALYSIS_PROVIDER_QUOTAS_ENABLED` | `taxonomy.analysis.provider-quotas.enabled` | `false` | Aktiviert ausdrücklich gemeinsame dauerhafte RPM-/TPM-/RPD-Limits und Provider-Sperrzeiten. Erfordert den Modus `artemis`, explizite Provider-/Zugangsdaten-Gruppen und Richtlinien sowie separat provisionierte Quota-State-Queues; die Laufzeit initialisiert oder befüllt sie nicht neu. |
| `TAXONOMY_ANALYSIS_ARTEMIS_BROKER_URL` | `taxonomy.analysis.artemis.broker-url` | leer | Im Modus `artemis` erforderlich. `tcp://` (oder Failover-Liste `(tcp://a,tcp://b)?ha=true`) bzw. `vm://`. Wird weder protokolliert noch im Health-Endpunkt angezeigt. |
| `TAXONOMY_ANALYSIS_ARTEMIS_USER` | `taxonomy.analysis.artemis.user` | leer | Broker-Benutzer; über ein Secret bereitstellen. |
| `TAXONOMY_ANALYSIS_ARTEMIS_PASSWORD` | `taxonomy.analysis.artemis.password` | leer | Broker-Passwort; nur über ein Secret, nie über Images oder eingecheckte Dateien. |
| `TAXONOMY_ANALYSIS_ARTEMIS_REQUIRE_TLS` | `taxonomy.analysis.artemis.require-tls` | `true` | Eine `tcp://`-URL muss `sslEnabled=true` enthalten; Klartext bricht den Start ab. Nur für ein isoliertes Netz oder lokale Tests auf `false` setzen. |
| `TAXONOMY_ANALYSIS_ARTEMIS_RETRY_INTERVAL_MS` | `taxonomy.analysis.artemis.retry-interval-ms` | `1000` | Anfangsintervall für Wiederverbindungen (100–60000 ms), verdoppelt bis 30 s. Unbegrenzte Versuche, blockieren den Start nie. |
| `TAXONOMY_ANALYSIS_ARTEMIS_CALL_TIMEOUT_MS` | `taxonomy.analysis.artemis.call-timeout-ms` | `30000` | Maximale Wartezeit auf eine Broker-Bestätigung (1000–300000 ms). Unbestätigte Aufgaben bleiben `WAITING_FOR_BROKER`. |
| `TAXONOMY_ANALYSIS_ARTEMIS_DESTINATION_PREFIX` | `taxonomy.analysis.artemis.destination-prefix` | `taxonomy.analysis` | Kleingeschriebenes, punktgetrenntes Präfix aller Analyse-Queues und -Adressen. |
| `TAXONOMY_ANALYSIS_WORKER_ENABLED` | `taxonomy.analysis.worker.enabled` | `true` | Ob diese Instanz Aufgaben-Queues konsumiert. Ein Coordinator konsumiert keine Worker-Queues. |
| `TAXONOMY_ANALYSIS_WORKER_SHARDS` | `taxonomy.analysis.worker.shards` | leer (alle acht Wurzeln) | Kommagetrennte Katalogwurzeln dieses Workers, z. B. `CP,IP`. Unbekannte oder doppelte Wurzeln brechen den Start ab. Worker verweigern nicht verfügbare Roots und fehlende exakte Quell-Snapshots. Die gemeinsame Relationsvorbereitung übernehmen die Rollen `all`/`coordinator`, unabhängig von den Root-Worker-Queues. |
| `TAXONOMY_ANALYSIS_WORKER_CONSUMERS_PER_SHARD` | `taxonomy.analysis.worker.consumers-per-shard` | `1` | Parallele Konsumenten je konfigurierter Queue (1–64). |
| `TAXONOMY_ANALYSIS_DISPATCH_RECOVERY_BATCH` | `taxonomy.analysis.dispatch.recovery-batch` | `200` | Versandabsichten pro Wiederherstellungsseite. |
| `TAXONOMY_ANALYSIS_DISPATCH_RECOVERY_LIMIT` | `taxonomy.analysis.dispatch.recovery-limit` | `5000` | Höchstzahl erneut veröffentlichter Absichten pro Lauf; der Rest wartet auf den nächsten Auslöser. |

Im Artemis-Modus werden ausgewählte Root- und Relation-Aufgaben über dauerhafte
Queues verteilt; `local` bleibt der kompatible Standard. Dispatch-Intents werden
in der Operationstransaktion gespeichert und nach Commit veröffentlicht.
Wiederherstellung läuft beim Start, nach Wiederverbindung oder über
`POST /api/admin/analysis/dispatch/repair`, ohne periodische Datenbankabfragen.
Das Helm-Profil hält `analysisBroker` außerhalb der Web-Readiness und nimmt ihn
in die Worker-Readiness auf. Broker-Verbindung beweist keine Provider-Verfügbarkeit.

Provider-Gleichzeitigkeit wird separat ausdrücklich aktiviert:

| Spring-Eigenschaft | Standard | Beschreibung |
|---|---|---|
| `taxonomy.analysis.provider-permits.enabled` | `false` | Dauerhafte Broker-Tokens vor jedem physischen HTTP-Versuch im Artemis-Modus verwenden. |
| `taxonomy.analysis.provider-permits.destination-prefix` | `taxonomy.analysis.provider-permits` | Queue-Präfix; die Quotengruppe wird angehängt. |
| `taxonomy.analysis.provider-permits.maximum-wait-ms` | `120000` | Maximale abbrechbare Wartezeit auf ein Token. |
| `taxonomy.analysis.provider-permits.provider-groups.<provider>` | leer | Explizite Quotengruppe, etwa `openai=shared-openai` und `custom-openai=shared-openai`. |

Neue Permit-Queues einmalig separat provisionieren; Anwendungsstarts erzeugen
keine Kapazität. Lokale RPM-/TPM-/RPD-Regeln bleiben getrennt von clusterweiter
Gleichzeitigkeit. TLS-Secrets, externe Broker-HA, Queue-Namen, DLQ/Expiry,
Hawtio-Administration und Helm-Skalierung beschreibt
[Betrieb mit externem Artemis](OPERATIONS_GUIDE.md#betrieb-mit-externem-artemis-broker).


### Clusterweite Quoten für physische Provider-Aufrufe

`taxonomy.analysis.provider-quotas.enabled=true` ist ausschließlich mit dem Artemis-Transport zulässig. Jede ausdrücklich zugeordnete Credential-/Accountgruppe besitzt genau eine dauerhafte Zustandsnachricht in einer exklusiven dauerhaften ANYCAST-Queue. Providername, URL oder API-Key erzeugen keine automatische Gruppierung. Nicht zugeordnete physische Provider werden bei aktivierter Funktion kontrolliert gesperrt; lokale ONNX-Ausführung und Recording-Replay benötigen keine HTTP-Quote.

| Spring-Property | Standard | Vertrag |
| --- | --- | --- |
| `taxonomy.analysis.provider-quotas.destination-prefix` | `taxonomy.analysis.provider-quotas` | Präfix der dauerhaften ANYCAST-Queue; die administrative Provisionierung muss dasselbe Präfix verwenden. |
| `taxonomy.analysis.provider-quotas.maximum-wait-ms` | `120000` | Begrenztes, abbrechbares Warten auf die kurze Ledgertransaktion. Das bestehende Gesamtlimit der Provider-Admission gilt weiterhin. |
| `taxonomy.analysis.provider-quotas.provider-groups.<provider>` | keine | Erforderliche explizite Accountgruppe, beispielsweise `openai=shared-openai`. |
| `taxonomy.analysis.provider-quotas.groups.<group>.rpm` | `0` | Dauerhafte Debits tatsächlicher Versuche in einem konservativen rollierenden 60-Sekunden-Fenster; 0 deaktiviert diese Dimension. |
| `taxonomy.analysis.provider-quotas.groups.<group>.rpd` | `0` | Rollierendes 24-Stunden-Fenster; konservativer als ein Tageswechsel-Reset. |
| `taxonomy.analysis.provider-quotas.groups.<group>.tpm` | `0` | Konservative Tokenreservierung pro Minute. Aktives TPM sperrt Transporte ohne belegten vollständigen Inputbound und realen vollständigen Outputcap vor HTTP. Der unten beschriebene explizite OpenAI-Responses-Snapshotadapter ist unterstützt; andere Built-in-/beigesteuerte Transporte bleiben vor HTTP gesperrt. |
| `taxonomy.analysis.provider-quotas.groups.<group>.input-upper-bound` | `0` | Nur für einen tatsächlich belegten TPM-Adapter: gesamter kompilierter Input einschließlich System-/Katalog-/Rollen-/Tool-Framing. Eine Zeichen-/Tokenschätzung genügt nicht. |
| `taxonomy.analysis.provider-quotas.groups.<group>.output-cap` | `0` | Tatsächlich gesendeter und erzwungener Outputcap einschließlich sichtbarer Ausgabe und Reasoning. |
| `taxonomy.analysis.provider-quotas.groups.<group>.token-adapter` | keiner | Versionierter unterstützter Tokenvertrag. Ein eingetragener Name allein macht einen Transport nicht unterstützt. |
| `taxonomy.analysis.provider-quotas.groups.<group>.clock-skew-millis` | `1000` | Verbindlicher maximaler absoluter UTC-Fehler aller beteiligten Prozesse/Broker; Fenster und Cooldowns behalten zusätzlich den doppelten Spielraum. |
| `taxonomy.analysis.provider-quotas.groups.<group>.maximum-reservations` | `20000` | Begrenzte Ledgerkapazität, gültig 1..20000. Bei RPD bleiben alle Versuche einen Tag gespeichert; die Kapazität muss die geplante Tageslast abdecken. Erschöpfung bleibt gesperrt. |

Die Policy muss genau alle zugeordneten Gruppen abdecken; unbekannte Limitkeys werden abgelehnt. Alle Rollen und der Provisioner müssen identische Limits, Clock-Bounds, Kapazität und Adapterversion verwenden. Worker-Einstellungen allein ändern keine laufende Gruppe: ihr Fingerprint verweigert absichtlich eine abweichende vorhandene Autorität. Admission vor einer geprüften Migration stoppen und verbleibende Budgets mit der Provider-Autorität abgleichen. [Betriebsverfahren](OPERATIONS_GUIDE.md#clusterweite-quoten-für-physische-provider-aufrufe).


#### Exakter OpenAI-Responses-Tokenvertrag

Nur `token-adapter=openai.responses.gpt-4o-mini-2024-07-18.v1` wird mit dem Built-in-Provider `openai`, dessen konfiguriertem Standardalias `gpt-4o-mini` und Standardendpoint unterstützt. Der ausdrücklich gewählte Adapter sendet den gepinnten Snapshot `gpt-4o-mini-2024-07-18` an Responses. Er lässt den vollständigen zustandslosen Prompt serverseitig zählen, prüft den vollständigen Inputbound und sendet anschließend identisches Modell/Input mit `truncation:"disabled"` und realem `max_output_tokens`-Cap. Outputcap höchstens 16384; Inputbound plus Outputcap höchstens 128000. Es gibt kein geschätztes Zeichen-/Tokenverhältnis und keine angenommene Framingkonstante.

Jeder Count-Versuch benötigt eine vollständige dauerhafte Request-/Tokenreservierung und bleibt bis zum Ablauf UNKNOWN. Generation benötigt eine eigene vollständige Reservierung. Für einen neuen logischen Aufruf müssen mindestens zwei Versuche und zwei vollständige Reservierungen möglich sein; Retries verbrauchen weitere. Der Vertrag begrenzt tatsächliche Inferenz-Tokens und garantiert nicht die Vermeidung von 429 durch OpenAIs geschätzte Ratenabrechnung. TPM-off behält den bisherigen Chat-Completions-Request und Fingerprint bei. [Wirevertrag und begrenzter Transport](OPERATIONS_GUIDE.md#unterstützter-openai-responses-tpm-adapter).
