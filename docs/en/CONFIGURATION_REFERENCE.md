# Taxonomy Architecture Analyzer — Configuration Reference

This document is the canonical inventory of deployment-facing environment variables recognised by the Taxonomy application. It is generated conceptually from the effective Spring property files, direct `@Value` bindings, feature flags and `@ConfigurationProperties` classes; a contract test keeps this table aligned with those sources.

Environment variables have higher precedence than `application*.properties`. Standard Spring variables such as `SPRING_DATASOURCE_URL` therefore override the same property populated through a Taxonomy-specific placeholder such as `TAXONOMY_DATASOURCE_URL`. Do not set both aliases for one deployment.

The values shown below are application defaults. Profile-specific files may deliberately override them. In particular:

| Active profile | Important effective defaults |
|---|---|
| default / `hsqldb` | in-memory HSQLDB, `ddl-auto=create`, heap Lucene, synchronous indexing, SpringDoc enabled |
| `production` | `ddl-auto=update`, filesystem Lucene, `write-sync`, audit logging and first-login password change enabled, SpringDoc disabled |
| `kubernetes` | `ddl-auto=validate`, heap Lucene by default, `write-sync`, audit logging enabled, SpringDoc disabled |
| `keycloak` | local account management and local password changes disabled; direct Word links disabled |

Several preferences (`taxonomy.llm.*`, `taxonomy.analysis.min-score`, `taxonomy.dsl.*`, `taxonomy.limits.max-*`, `taxonomy.diagram.policy` and the request-rate limit) are committed into the repository-backed preferences store when it is first initialised. After that point, a value changed through the administration UI/API can supersede a changed process environment until the stored preference is changed again.

`DOMAIN`, `JAVA_OPTS`, OpenTelemetry agent variables and other Docker/Helm wrapper settings are not Taxonomy application variables. They remain documented in the corresponding deployment guide. Secrets must be supplied through the platform secret store and must never be committed.

## Startup, profiles, catalogue and lifecycle

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `PORT` | `server.port` | `8080` | HTTP listener port. |
| `SPRING_PROFILES_ACTIVE` | Spring profile selection | default profile `hsqldb` | Comma-separated profiles, for example `production,postgres` or `postgres,kubernetes`. |
| `TAXONOMY_INIT_ASYNC` | `taxonomy.init.async` | `false`; `true` in the `kubernetes` profile | Makes login and the application shell available while catalogue and search recovery run in the background. HTTP readiness admits traffic; catalogue-dependent APIs remain guarded until their data/index preparation succeeds. `/api/status/startup` reports each feature and its progress. |
| `TAXONOMY_INIT_RELOAD_EXISTING` | `taxonomy.init.reload-existing` | `false` | Destructively reloads the configured catalogue even when persisted nodes already exist. Use only after a restorable backup. |
| `TAXONOMY_LAZY_INIT` | `spring.main.lazy-initialization` | `true` | Defers most Spring beans. `TaxonomyService` remains eager so catalogue readiness is authoritative. |
| `TAXONOMY_THYMELEAF_CACHE` | `spring.thymeleaf.cache` | `true` | Caches compiled templates; normally disable only during local UI development. |
| `TAXONOMY_UI_CUSTOM_STYLESHEET` | `taxonomy.ui.custom-stylesheet` | empty | Path to an operator-supplied CSS file; see [styling](CUSTOM_STYLES.md). |
| `TAXONOMY_SPRINGDOC_ENABLED` | SpringDoc API and UI switches | base `true`; production/Kubernetes `false` | Creates or suppresses `/v3/api-docs` and Swagger UI. This is independent of the authorization switch below. |
| `TAXONOMY_FORWARD_HEADERS_STRATEGY` | `server.forward-headers-strategy` in Kubernetes profile | `framework` | Controls interpretation of trusted ingress `Forwarded`/`X-Forwarded-*` headers. |
| `TAXONOMY_SHUTDOWN_TIMEOUT` | `spring.lifecycle.timeout-per-shutdown-phase` in Kubernetes profile | `30s` | Maximum graceful shutdown phase duration. |
| `TAXONOMY_LOG_FILE` | `logging.file.name` in Kubernetes profile | empty | Optional log file. Keep empty with a read-only container filesystem and collect stdout instead. |
| `TAXONOMY_CATALOGUE_RESOURCE` | `taxonomy.catalogue.resource` | bundled `C3_Taxonomy_Catalogue_25AUG2025.xlsx` | Excel baseline used for catalogue loading and report provenance. |
| `TAXONOMY_CATALOGUE_OVERLAY_ENABLED` | `taxonomy.catalogue.overlay.enabled` | `true` | Applies the versioned, fail-closed JSON overlay to the Excel baseline and reconciles persisted rows idempotently. |
| `TAXONOMY_CATALOGUE_OVERLAY_RESOURCE` | `taxonomy.catalogue.overlay-resource` | `classpath:data/nato-taxonomy.json` | Overlay resource containing explicit parent corrections, product roles, secondary classifications and review metadata. |
| `TAXONOMY_REPORT_TIME_ZONE` | `taxonomy.report.time-zone` | `Europe/Berlin` | Zone identifier used when rendering decision-report timestamps. |
| `TAXONOMY_MAIL_STATUS_PORTAL_URL` | `taxonomy.mail.status-portal-url` | empty | Optional HTTPS dashboard URL for email receipts. Recipients must be able to open both the portal and the configured HTTPS Taxonomy coordinator from their browser. New receipt links carry the encoded status API URL in a `#status=` fragment. The configured portal origin can read the token-scoped JSON status with a credentialless GET. If unset, receipts use Taxonomy's built-in page. |
| `TAXONOMY_EXPORT_PUBLIC_BASE_URL` | `taxonomy.export.public-base-url` | empty | Optional trusted public application URL for saved-requirement editing links in Visio exports. Use an absolute HTTP(S) URL with any deployment context path, without credentials, query, fragment or encoded path. Empty leaves the link unavailable; normal sign-in and authorization still apply. |
| `GIT_COMMIT` | `git.commit.id` | unset | Preferred build/source commit recorded in decision-report provenance. |
| `GITHUB_SHA` | fallback for `git.commit.id` | `unknown` | Used only when `GIT_COMMIT` is absent. |
| `TAXONOMY_SCHEMA_MIGRATION_ENABLED` | `taxonomy.schema-migration.enabled` | `true` | Runs idempotent portable schema-contract migrations. Disable only for controlled diagnostics. |
| `TAXONOMY_COMMIT_INDEX_SEARCH_REBUILD_EMPTY` | `taxonomy.commit-index.search-rebuild-empty` | `true` | Verifies complete commit-search content and scope at startup and repairs missing/stale indexes. `false` bypasses all startup verification and recovery; use only for a controlled diagnostic start. |
| `TAXONOMY_JGIT_STORAGE_LEGACY_ADOPTION` | `taxonomy.jgit-storage.legacy-adoption` | `false` | One-start opt-in for the fail-closed legacy JGit schema adoption path. Requires backup and preflight; reset to `false` afterwards. |
| `TAXONOMY_GIT_BOOTSTRAP` | `taxonomy.git.bootstrap` | `true` | Creates the initial `draft` commit after catalogue readiness when the system repository is empty. |
| `TAXONOMY_FEATURES_MULTI_REPOSITORY_API_ENABLED` | `taxonomy.features.multi-repository-api.enabled` | `false` | Enables the currently opt-in `/api/repositories` management surface. It does not weaken repository membership checks. |
| `TAXONOMY_PLUGINS_DYNAMIC_ENABLED` | `taxonomy.plugins.dynamic.enabled` | `false` | Enables the ADMIN/CSRF-protected runtime lifecycle for stateless export/renderer plugins on a standalone instance. Stateful feature JARs remain startup-only. |
| `TAXONOMY_PLUGINS_DYNAMIC_CLUSTERED` | `taxonomy.plugins.dynamic.clustered` | `false` | Marks a shared/clustered deployment and rejects dynamic lifecycle operations. Non-local analysis transport or a runtime role other than `all` also enforces this restriction, regardless of this flag. |
| `TAXONOMY_BACKUP_ENABLED` | `taxonomy.backup.enabled` | `false` | Enables the portable-backup writer boundary. All instances sharing a database must use the same setting. Public export/restore is not yet released. |
| `TAXONOMY_BACKUP_WRITER_LEASE_SECONDS` | `taxonomy.backup.writer-lease-seconds` | `300` | Maximum lifetime of a runtime write section, in seconds (1–1800). Expired writers are rejected before commit. |
| `TAXONOMY_BACKUP_STARTUP_WAIT_SECONDS` | `taxonomy.backup.startup-wait-seconds` | `30` | Maximum seconds to wait for startup maintenance ownership. Failed startup leaves its hold in place for explicit operator recovery. |
| `TAXONOMY_BACKUP_DIRECTORY` | `taxonomy.backup.directory` | `./data/backups` | Durable private shared volume for all instances; atomic rename must be supported. |
| `TAXONOMY_BACKUP_SOURCE_CONTENT_DIRECTORY` | `taxonomy.backup.source-content-directory` | `./data/source-content` | Root containing retained source-version files for the explicitly enabled current-export preview; missing or changed original bytes fail capture. Separate from the backup artifact volume. |
| `TAXONOMY_BACKUP_KEYSET_FILE` | `taxonomy.backup.keyset-file` | `empty / leer` | Read-only external Tink Streaming AEAD keyset mount, outside the backup directory. Empty disables secret exports. |
| `TAXONOMY_BACKUP_HEAVY_CONCURRENCY` | `taxonomy.backup.jobs.heavy-concurrency` | `1` | Installation-wide concurrent history/installation jobs (1–8). |
| `TAXONOMY_BACKUP_CURRENT_CONCURRENCY` | `taxonomy.backup.jobs.current-concurrency` | `2` | Installation-wide concurrent current/selected-state jobs (1–32). |
| `TAXONOMY_BACKUP_QUEUE_CAPACITY` | `taxonomy.backup.jobs.queue-capacity` | `64` | Maximum queued jobs (1–1000); one active export per principal. |
| `TAXONOMY_BACKUP_JOB_LEASE_SECONDS` | `taxonomy.backup.jobs.lease-seconds` | `30` | Database-clock worker lease (1–1800 seconds); expired owners cannot publish. |
| `TAXONOMY_BACKUP_RETENTION_HOURS` | `taxonomy.backup.jobs.retention-hours` | `24` | Retention of completed jobs and artifacts, at most 720 hours. |
| `TAXONOMY_BACKUP_MAX_RETAINED_BYTES` | `taxonomy.backup.jobs.max-retained-bytes` | `68719476736` | 64 GiB retained artifact quota; expired files count until deletion succeeds. |
| `TAXONOMY_BACKUP_MAX_TEMPORARY_BYTES` | `taxonomy.backup.jobs.max-temporary-bytes` | `77309411328` | 72 GiB temporary quota, reserving 24 GiB per worker. Failed jobs retain reservations until cleanup. Minimum 24 GiB. |

The default workbook `data/bilingual/C3_Taxonomy_Catalogue_25AUG2025.xlsx` contains German project translations in the `Title DE` and `Description DE` columns. The source edition remains at `data/C3_Taxonomy_Catalogue_25AUG2025.xlsx`. On a standard installation with the retained original edition or the earlier edition with German titles, the application adds the translations to matching existing nodes and keeps the earlier catalogue generation for historical projects. The first fully bilingual edition also receives the corrected German description of contract award (BP-1101) when its translations still match the retained edition. Locally edited translations are preserved. A custom workbook can include the two translation columns anywhere in its named columns. German views fall back to the English text when a translation is missing.

The German descriptions are machine-assisted working translations with selected entries edited by hand. In German, hovering over a taxonomy title reveals its English original. The architecture editor shows the bilingual source definition under **Catalogue entry**.

Full catalogue DSL exports and elements adopted from a revision-bound catalogue keep their page code and carry the source UUID in `x-catalogue-uuid`. ADMBw native references are selected from the actual target repository. A source UUID alone cannot establish that mapping.

### Configuring catalogue roots

The optional worksheet `Catalogue Definition` defines which worksheets contain taxonomy nodes, their root codes, their DSL element types and permitted relation directions. A workbook without this sheet uses the eight standard roots. The following rows add a museum collection to the standard catalogue.

| Column A | Column B | Column C | Column D |
|---|---|---|---|
| `catalogue-definition-v1` | `museum-1` | `standard-v1` | |
| `root` | `Museum Collections` | `MC` | `MuseumCollection` |
| `direction` | `MC` | `USES` | `IP` |

Set C1 to `empty` to supply the complete root list and its directions. Each declared sheet must exist. Use its usual **Page**, **Title** and **Parent** columns for each node's identifier, name and immediate parent. A child may refer to its parent by workbook code or UUID. Each direction names a supported relation type, its source root and its target root. The importer rejects an unrecognized relation type. Existing analysis depth, call and work limits also apply to configured roots. The relation report retains the unassessed branch when a limit cuts traversal short.

The journal stores the workbook and overlay bytes used by each import. Projects with a recorded revision can read that generation after another import replaces the current catalogue. Configure worker shards with the new root code when assigning individual workers to that root.

## Model Git commit signatures

These settings apply to Taxonomy's internally generated model commits in personal and central repositories. See [Model commit signing](MODEL_COMMIT_SIGNING.md) for key provisioning, trust and rotation.

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `TAXONOMY_GIT_SIGNING_ENABLED` | `taxonomy.git.signing.enabled` | `false` | Signs new model commits with the operator-provided OpenPGP service key. Invalid signing configuration fails closed. |
| `TAXONOMY_GIT_SIGNING_SECRET_KEY_FILE` | `taxonomy.git.signing.secret-key-file` | empty | Path to the externally mounted private OpenPGP key. Keep the key outside Git and backups. |
| `TAXONOMY_GIT_SIGNING_PASSPHRASE` | `taxonomy.git.signing.passphrase` | empty | Passphrase for an encrypted private key; supply through the platform secret store. |
| `TAXONOMY_GIT_SIGNING_TRUSTED_PUBLIC_KEY_FILES` | `taxonomy.git.signing.trusted-public-key-files` | empty | Comma-separated paths to trusted public OpenPGP keys used to verify incoming history. |
| `TAXONOMY_GIT_SIGNING_TRUSTED_PUBLIC_KEY_DIRECTORY` | `taxonomy.git.signing.trusted-public-key-directory` | empty | Directory of additional trusted public OpenPGP keys. |
| `TAXONOMY_GIT_SIGNING_REQUIRE_SIGNATURES` | `taxonomy.git.signing.require-signatures` | `false` | Rejects unsigned incoming commits when enabled. Present signatures are checked even when signing and this requirement are disabled. |

## Database and Hibernate Search

`TAXONOMY_DATASOURCE_URL` is the placeholder used by the supplied database profiles. `SPRING_DATASOURCE_URL` is Spring Boot's direct binding for the same `spring.datasource.url` property and has higher precedence. Choose one. The HSQLDB-specific pool variables below do not currently alter the fixed pool settings in the PostgreSQL, MSSQL or Oracle profile.

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `TAXONOMY_DATASOURCE_URL` | `spring.datasource.url` through supplied DB profiles | profile-dependent | Taxonomy alias for the JDBC URL. |
| `SPRING_DATASOURCE_URL` | direct Spring binding to `spring.datasource.url` | unset | JDBC URL used by the Helm chart; overrides the Taxonomy alias when both are present. |
| `SPRING_DATASOURCE_USERNAME` | `spring.datasource.username` | HSQLDB `sa`; PostgreSQL/Oracle `taxonomy`; MSSQL `sa` | Database account. Always use a secret-backed production value. |
| `SPRING_DATASOURCE_PASSWORD` | `spring.datasource.password` | profile development defaults | Database password. Production must use a secret. |
| `TAXONOMY_DB_MIN_IDLE` | HSQLDB Hikari `minimum-idle` | `1` | Minimum idle connections for the HSQLDB profile only. |
| `TAXONOMY_DB_MAX_POOL_SIZE` | HSQLDB Hikari `maximum-pool-size` | `4` | Maximum HSQLDB pool size. |
| `TAXONOMY_DB_CONNECTION_TIMEOUT_MS` | HSQLDB Hikari connection timeout | `30000` | HSQLDB connection-acquisition timeout in milliseconds. |
| `TAXONOMY_DDL_AUTO` | `spring.jpa.hibernate.ddl-auto` | base `create`; production `update`; Kubernetes `validate` | Hibernate schema action. Never use `create` against persistent data. PostgreSQL/Flyway deployments should normally use `validate`. |
| `TAXONOMY_SEARCH_DIRECTORY_TYPE` | Hibernate Search Lucene directory type | base/Kubernetes `local-heap`; production `local-filesystem` | Selects in-memory or filesystem Lucene storage. Multi-replica coordination is not provided by these local modes. |
| `TAXONOMY_SEARCH_DIRECTORY_ROOT` | Hibernate Search directory root | `/app/data/lucene-index` | Root used by `local-filesystem`; ignored by `local-heap`. |
| `TAXONOMY_SEARCH_SYNC_STRATEGY` | Hibernate Search indexing-plan synchronization | base `sync`; production/Kubernetes `write-sync` | `sync` waits for reader refresh; `write-sync` waits for writes but improves throughput. |

## Generative LLM providers and analysis preferences

A full Copilot run needs a configured generative provider. `LOCAL_ONNX` supplies limited local semantic scoring only; it is not a generative chat model. When `LLM_PROVIDER` is empty, complete providers are detected in this order: Gemini, OpenAI, DeepSeek, Qwen, Llama, Mistral, then `CUSTOM_OPENAI`.

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `LLM_PROVIDER` | `llm.provider` | empty / auto-detect | `GEMINI`, `OPENAI`, `DEEPSEEK`, `QWEN`, `LLAMA`, `MISTRAL`, `CUSTOM_OPENAI` or `LOCAL_ONNX`. |
| `LLM_MOCK` | `llm.mock` | `false` | Uses deterministic fixture analysis. Intended for CI, screenshots and offline tests, not real architecture decisions. |
| `GEMINI_API_KEY` | `gemini.api.key` | empty | Gemini credential. |
| `OPENAI_API_KEY` | `openai.api.key` | empty | OpenAI credential. |
| `DEEPSEEK_API_KEY` | `deepseek.api.key` | empty | DeepSeek credential. |
| `DASHSCOPE_API_KEY` | `qwen.api.key` | empty | Alibaba DashScope/Qwen credential. |
| `LLAMA_API_KEY` | `llama.api.key` | empty | Llama API credential. |
| `MISTRAL_API_KEY` | `mistral.api.key` | empty | Mistral credential. |
| `CUSTOM_LLM_URL` | `custom.llm.url` | empty | Full OpenAI-compatible Chat Completions URL. Guided Helm/native checks require HTTPS except exact loopback HTTP; no embedded credentials, query, fragment or whitespace. |
| `CUSTOM_LLM_MODEL` | `custom.llm.model` | empty | Model identifier sent unchanged to the custom endpoint; required with `CUSTOM_OPENAI`. |
| `CUSTOM_LLM_API_KEY` | `custom.llm.api.key` | empty | Optional bearer token for the custom endpoint. Empty means no `Authorization` header. |
| `CUSTOM_LLM_CONTEXT_WINDOW_TOKENS` | `custom.llm.context-window-tokens` | `0` | Operator-configured model context capacity, 0–1000000000 tokens; zero means unknown. A known capacity must exceed the output allowance. Input admission uses an estimate, not a tokenizer count. |
| `CUSTOM_LLM_MAX_OUTPUT_TOKENS` | `custom.llm.max-output-tokens` | `4096` | Output allowance, 1–1000000 tokens, reserved when the context capacity is known and sent as the ceiling for opted completion requests. |
| `CUSTOM_LLM_STRUCTURED_OUTPUT_ENABLED` | `custom.llm.structured-output-enabled` | `true` | Sends a JSON schema for opted custom completion requests, including relation discovery. Disable for endpoints without schema support. |
| `TAXONOMY_LLM_RPM` | repository-backed preference `taxonomy.llm.rpm` | `5` | Outbound per-provider request budget per minute. |
| `TAXONOMY_LLM_TIMEOUT_SECONDS` | repository-backed preference `taxonomy.llm.timeout-seconds` | `30` | HTTP timeout for an individual LLM call. |
| `TAXONOMY_ANALYSIS_MIN_SCORE` | repository-backed preference `taxonomy.analysis.min-score` | `70` | Minimum 0–100 relevance used by ordinary architecture-view selection. |
| `TAXONOMY_ANALYSIS_REASON_LENGTH` | repository-backed preference `taxonomy.analysis.reason-length`; runtime key `analysis.reason-length` | `standard` | Reason length for new analyses: `short` (one sentence), `standard` (one or two), `detailed` (three to five substantive sentences). Admitted runs retain their captured choice. |
| `TAXONOMY_ANALYSIS_PRODUCT_BATCH_SIZE` | `taxonomy.analysis.product.batch-size` | `10` | Concrete Information Products in one independent suitability request (1–10); values are sorted deterministically before batching. Higher values fail startup closed. |
| `TAXONOMY_ANALYSIS_PRODUCT_MIN_SCORE` | `taxonomy.analysis.product.min-score` | `50` | Independent 0–100 suitability threshold for concrete products. Lower values become explicit zeroes and can create a structured product-coverage gap. |
| `TAXONOMY_RATE_LIMIT_PER_MINUTE` | repository-backed preference `taxonomy.rate-limit.per-minute` | `10` | Admitted LLM requests per stable authenticated identity and minute; exactly `0` disables, negative values fail closed to `1`. |

The incoming quota runs after authorization. Verified local and STABLE Keycloak logins share one budget per stable principal ID. In LEGACY mode, Keycloak browser and bearer logins share the immutable `iss`/`sub` pair. Forwarding headers and peer addresses are not quota identities. Rejected requests do not allocate state. The bounded in-memory counters expire after inactivity and return HTTP `429` with `Retry-After` and `Cache-Control: no-store`. They are scoped to one application instance, so multi-replica deployments require an outer distributed quota if a cluster-wide budget is required. The same matching contract applies at the root context and below a prefix such as `/taxonomy`.

## Multi-user analysis admission

These are server-startup settings, not repository-backed Preferences. Analysis
permits and waiting places are separate; waiting operations are `QUEUED`, not
`RUNNING`. The HTTP limits below apply **per configured provider**, not to a
single global pool across all providers. They include every physical retry.
All limits are **process-local**, not cluster-wide across multiple Rancher pods.

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `TAXONOMY_ANALYSIS_MAX_CONCURRENT_JOBS` | `taxonomy.analysis.max-concurrent-jobs` | `4` | Simultaneously executing full analyses admitted through the shared registry; 1–64. |
| `TAXONOMY_ANALYSIS_QUEUE_CAPACITY` | `taxonomy.analysis.queue-capacity` | `16` | Live waiting places, independent of execution permits; 1–10000. Not the total persisted portfolio backlog. |
| `TAXONOMY_ANALYSIS_MAX_CONCURRENT_JOBS_PER_USER` | `taxonomy.analysis.max-concurrent-jobs-per-user` | `min(2, global running limit)`; profile: `2` | Simultaneous analyses per username; at least 1 and no greater than the global running limit. |
| `TAXONOMY_ANALYSIS_QUEUE_CAPACITY_PER_USER` | `taxonomy.analysis.queue-capacity-per-user` | `min(8, global queue capacity)`; profile: `8` | Live waiting places per username; at least 1 and no greater than the global queue capacity. |
| `TAXONOMY_ANALYSIS_MAXIMUM_QUEUE_WAIT_SECONDS` | `taxonomy.analysis.maximum-queue-wait-seconds` | `1800` | Maximum live-admission wait in seconds; 1–86400. The existing operation deadline may stop a run earlier. |
| `TAXONOMY_LLM_MAX_CONCURRENT_REQUESTS` | `taxonomy.llm.max-concurrent-requests` | `4` | Simultaneous physical HTTP requests per provider; 1–64. Independent of requests per minute. |
| `TAXONOMY_LLM_REQUEST_QUEUE_CAPACITY` | `taxonomy.llm.request-queue-capacity` | `64` | Waiting physical HTTP attempts per provider; 1–10000. Applies to interactive requests as well as full analyses. |
| `TAXONOMY_LLM_MAXIMUM_QUEUE_WAIT_SECONDS` | `taxonomy.llm.maximum-queue-wait-seconds` | `120` | Maximum wait for provider admission in seconds; 1–86400. This is not the HTTP response timeout. |

The optional `multiuser-analysis` profile supplies explicit aliases for these
variables and raises the portfolio-worker default from `1` to `4`. Add the profile
to the existing storage/security profiles, rather than replacing them. Without it,
the registry computes the per-user defaults from the global limits; with it, the
per-user defaults are fixed at `2` and `8`, so also lower them when lowering their
global limits. Invalid combinations fail startup rather than disabling limits.
Provider-specific property overrides use
`taxonomy.llm.providers.<lowercase-provider>.<property-suffix>`, for example
`taxonomy.llm.providers.custom_openai.max-concurrent-requests=2`.

See [Multi-user analysis](MULTIUSER_ANALYSIS.md) for cancellation, waiting-state
presentation, existing executor queues, and the single-executing-instance boundary.

## Requirement-scoped relationship search

This phase is enabled by default and uses the selected generative provider. An explicit
`false` override retains legacy score-based analysis; errors never select it automatically.
Administrators can change the five budget settings under **Settings (⚙) → Server settings →
Relationship Search** without restarting. The environment supplies their defaults;
saved Preferences values take precedence. Older Preferences without these keys receive
the deployment defaults without creating a commit merely by reading them. Enabled,
depth, batch and prompt limits remain startup settings. The budgets
bound this phase's logical evaluation attempts (contribution extraction,
navigation and verification), not earlier category scoring, physical HTTP retries
or cumulative billed tokens. Exhausted limits preserve completed evidence and
explicitly report unfinished work; they do not certify that no relationship exists.
Saved answers are reused without consuming another call. New executions use the
current runtime limits, including after a budget increase for saved work. The
initial allowance is capped by the remaining total budget for that search. Automatic
continuation can extend it and admit more source/work sections in the same operation,
up to the cumulative limit; it does not require another browser request per section.

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_ENABLED` | `taxonomy.analysis.relations.hierarchical.enabled` | `true` | Enables requirement-scoped relationship discovery instead of score-only inference. Original requirements and active architecture are not automatically adopted or overwritten. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_MAX_CALLS` | `taxonomy.analysis.relations.hierarchical.max-calls`; runtime key `analysis.relations.max-calls` | `256` | Initial allowance for new model evaluation attempts, 0–10000. Automatic continuation may extend it up to the remaining total. Saved answers do not consume it. Zero allows no new evaluations and leaves work explicitly unassessed. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_MAX_TOTAL_CALLS` | `taxonomy.analysis.relations.hierarchical.max-total-calls`; runtime key `analysis.relations.max-total-calls` | `4096` | Cumulative maximum new relation-evaluation attempts for one saved search across automatic and manual continuation, 0–10000. Each execution is capped by the remaining total. Raising this limit allows saved work to continue without repeating successful answers. Zero allows no new evaluations. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_AUTO_CONTINUE` | `taxonomy.analysis.relations.hierarchical.auto-continue`; runtime key `analysis.relations.auto-continue` | `true` | Extends the initial allowance and admits further source/work sections in the same operation while total budget remains. Open domain questions retain their explicit decision path. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_MAX_DEPTH` | `taxonomy.analysis.relations.hierarchical.max-depth` | `8` | Navigation depth limit, 0–100. A depth-limited branch remains unfinished rather than becoming a negative finding. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_BATCH_SIZE` | `taxonomy.analysis.relations.hierarchical.batch-size` | automatic: custom `3`, other `10` | Maximum offered candidates per coherent group, 1–100. Prompt size can reduce the group further. It is not a total-run call budget. |
| `TAXONOMY_RELATION_BATCH_SIZE` | fallback for `taxonomy.analysis.relations.hierarchical.batch-size` | automatic | Short alias used when the hierarchical batch-size property is unset; the same limits and provider defaults apply. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_MAX_PROMPT_CHARACTERS` | `taxonomy.analysis.relations.hierarchical.max-prompt-characters` | automatic: custom `16000`, other `120000` | Prompt and schema packing limit, 1–120000 characters. The selected model's lower input allowance also applies. Whole descriptions are preserved; oversized candidates remain unassessed. |
| `TAXONOMY_RELATION_MAX_PROMPT_CHARACTERS` | fallback for `taxonomy.analysis.relations.hierarchical.max-prompt-characters` | automatic | Short alias used when the hierarchical prompt-limit property is unset; the same limits and provider defaults apply. |
| `TAXONOMY_RELATION_REVIEWED_SOURCE_QUOTES` | `taxonomy.analysis.relations.reviewed-source-quotes` | `false` | Enable passage-level quote review for new candidate analyses. This helps small models avoid unsupported mappings from copied excerpts. Semantic paraphrases without a matching catalogue cue or fragment role may remain open for review. Saved analyses retain their original setting. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_MAX_WORK_ITEMS` | `taxonomy.analysis.relations.hierarchical.max-work-items`; runtime key `analysis.relations.max-work-items` | `4096` | Maximum new navigation/verification work items per section, 1–100000. Automatic continuation can admit further sections. Saved answers do not consume this limit; deferred work can be continued. |
| `TAXONOMY_ANALYSIS_RELATIONS_HIERARCHICAL_MAX_SOURCES` | `taxonomy.analysis.relations.hierarchical.max-sources`; runtime key `analysis.relations.max-sources` | `128` | Maximum new source contributions admitted per section, 1–256. Automatic continuation can admit further sections. All eligible sources remain in the plan; continuation reuses saved answers and advances to pending sources. |

## LLM record/replay tooling

These switches are for deterministic test evidence. A production process should normally leave all of them disabled.

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `LLM_RECORD` | `llm.record` | `false` | Records prompts and raw live responses. |
| `LLM_REPLAY` | `llm.replay` | `false` | Replays a response whose prompt hash is already recorded. |
| `LLM_REPLAY_FALLBACK` | `llm.replay.fallback` | `error` | `live` permits a missing recording to call the real provider and record it; any other value remains fail-closed. |
| `LLM_PRUNE` | `llm.prune` | `false` | Marks manifest entries not replayed in the current JVM as stale. |
| `LLM_PRUNE_DELETE` | `llm.prune.delete` | `false` | Deletes stale recording files when pruning runs. |
| `LLM_RECORDINGS_DIR` | `llm.recordings.dir` | auto-detected test resource directory | Explicit recording directory. Its manifest is mutable; do not point production at a committed source tree. |

## Local embeddings and vector indexing

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `TAXONOMY_EMBEDDING_ENABLED` | `embedding.enabled` | `false` | Enables local embedding inference and semantic search. Independent of the selected chat provider. |
| `TAXONOMY_EMBEDDING_MODEL_PROFILE` | `embedding.model.profile` | `MULTILINGUAL_MINILM_L12` | Selects model identity, pooling, token limit and default query prefix. `BGE_SMALL_EN` retains the legacy English model contract. |
| `TAXONOMY_EMBEDDING_MODEL_DIR` | `embedding.model.dir` | empty | Mounted, pre-downloaded model directory. Preferred for offline and Kubernetes deployments. |
| `TAXONOMY_PREVIEW_VECTOR_DIRECTORY` | `embedding.preview.cache-directory` | empty | Optional directory for prepared catalogue vectors. Mount a writable persistent volume to reuse vectors after a pod restart. The two cache slots contain only derived catalogue data. Use a directory outside the model bundle. |
| `TAXONOMY_EMBEDDING_MODEL_NAME` | `embedding.model.name` | empty | Empty uses the selected profile's pinned URL. An explicit remote reference or local path is used when no directory is supplied. |
| `TAXONOMY_EMBEDDING_QUERY_PREFIX` | `embedding.query.prefix` | unset; profile default | Unset uses the selected profile's prefix (none for multilingual MiniLM; English retrieval prefix for BGE). An explicitly empty value disables the prefix. |
| `TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD` | `embedding.allow-download` | `false` | Explicitly permits runtime model download. Also requires suitable network policy/egress. |
| `TAXONOMY_EMBEDDING_INDEX_LOADER_THREADS` | `embedding.index.loader-threads` | `2`, clamped to at least `1` | Object-loader threads for each bounded mass-indexing phase. More threads also mean more simultaneous local inference. |
| `TAXONOMY_EMBEDDING_INDEX_BATCH_SIZE` | `embedding.index.batch-size` | `16`, clamped to at least `1` | Number of entities loaded per indexing batch. |

The default multilingual profile uses 384 dimensions, mean pooling, unit normalization, a 128-token limit and no query or document prefix. `BGE_SMALL_EN` retains CLS pooling, a 512-token limit and its English query prefix. Selecting `LOCAL_ONNX` alone does not enable embeddings. Provision a matching mounted bundle using the [pinned model provisioning guide](../testing/multilingual-model-provisioning.md); no runtime downloads occur by default. Rebuild the semantic index and discard cached vectors when switching profiles: identical dimensions do not make different models' vectors comparable.

## Copilot and Autopilot

The historical variable name `TAXONOMY_AI_AUTOPILOT_MAX_ARCHITECTURE_NODES` is retained unchanged. Its property is `taxonomy.ai.max-architecture-nodes`, and it applies to both the manual Copilot and Autopilot. A manual request cannot exceed this operator ceiling. The portfolio analysis service also enforces `TAXONOMY_LIMITS_MAX_ARCHITECTURE_NODES`, so the effective ceiling is the lower of the two; keep the AI limit less than or equal to the general limit.

Profiles accept `STANDARD`, `FULL` and `EXHAUSTIVE`. Verification-pass counts must be between 1 and 3; `EXHAUSTIVE` always performs at least two passes. Passes inside one operation run sequentially. Coordinator concurrency controls different operations, not passes within one operation.

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `TAXONOMY_AI_COST_POLICY` | `taxonomy.ai.cost-policy` | `METERED` | Operator declaration. Unattended Autopilot requires `UNMETERED`; manual Copilot works with a configured metered provider. |
| `TAXONOMY_AI_COPILOT_PROFILE` | `taxonomy.ai.copilot.profile` | `FULL` | Default profile for manually initiated runs. |
| `TAXONOMY_AI_AUTOPILOT_PROFILE` | `taxonomy.ai.autopilot.profile` | `EXHAUSTIVE` | Default profile for unattended runs. |
| `TAXONOMY_AI_COPILOT_VERIFICATION_PASSES` | `taxonomy.ai.copilot.verification-passes` | `1` | Manual default, constrained to 1–3 and adjusted upward when required by the profile. |
| `TAXONOMY_AI_AUTOPILOT_VERIFICATION_PASSES` | `taxonomy.ai.autopilot.verification-passes` | `2` | Autopilot default, constrained to 1–3 and at least 2 for `EXHAUSTIVE`. |
| `TAXONOMY_AI_AUTOPILOT_MAX_ARCHITECTURE_NODES` | `taxonomy.ai.max-architecture-nodes` | `50`, minimum `1` | Operator ceiling for nodes in architecture views created by manual Copilot and Autopilot. Higher values increase processing, snapshot and diagram size; they do not increase project requirement batches. |
| `TAXONOMY_AI_AUTOPILOT_ENABLED` | `taxonomy.ai.autopilot.enabled` | `false` | Explicit opt-in to unattended execution. It is insufficient without the cost policy and provider settings. |
| `TAXONOMY_AI_AUTOPILOT_ON_REQUIREMENT_SAVE` | `taxonomy.ai.autopilot.on-requirement-save` | `true` | Starts Autopilot after saving a new immutable requirement version, but only when Autopilot is otherwise ready. |
| `TAXONOMY_AI_AUTOPILOT_PROVIDER` | `taxonomy.ai.autopilot.provider` | empty | Explicit provider for unattended work. It must be configured and is never inferred to be unmetered. |
| `TAXONOMY_AI_AUTOPILOT_PROPOSE_SOLUTIONS` | `taxonomy.ai.autopilot.propose-solutions` | `true` | Creates deterministic `PROPOSED` solution links for non-`STANDARD` Autopilot profiles. |
| `TAXONOMY_AI_AUTOPILOT_PROPOSE_PRODUCTS` | `taxonomy.ai.autopilot.propose-products` | `true` | Creates `CANDIDATE` product proposals for non-`STANDARD` Autopilot profiles. |
| `TAXONOMY_AI_AUTOPILOT_MAX_PROJECT_REQUIREMENTS` | `taxonomy.ai.autopilot.max-project-requirements` | `50`; valid 1–500 | Maximum explicit project-level Autopilot batch. Oversized selections are rejected, never silently truncated. |
| `TAXONOMY_AI_PRODUCT_PROPOSALS_MINIMUM_COVERAGE` | `taxonomy.ai.product-proposals.minimum-coverage` | `25`, clamped to 0–100 | Minimum overlapping confirmed catalogue coverage for deterministic product proposals. |
| `TAXONOMY_AI_PRODUCT_PROPOSALS_MINIMUM_CONFIDENCE` | `taxonomy.ai.product-proposals.minimum-confidence` | `0.25`, clamped to 0–1 | Minimum fraction of a solution's confirmed nodes covered by a candidate product. |
| `TAXONOMY_AI_MAXIMUM_RUNTIME_SECONDS` | `taxonomy.ai.maximum-runtime-seconds` | `1800`, minimum effective `60` | How long the coordinator waits for a pass. Persisted jobs remain recoverable after the wait ends. |
| `TAXONOMY_AI_COORDINATOR_MAX_CONCURRENT_OPERATIONS` | `taxonomy.ai.coordinator.max-concurrent-operations` | `4`; valid 1–64 | Number of Copilot/Autopilot operations coordinated in parallel. Does not parallelise one operation's verification passes. |
| `TAXONOMY_AI_COORDINATOR_QUEUE_CAPACITY` | `taxonomy.ai.coordinator.queue-capacity` | `100`; valid 1–10000 | In-memory coordinator queue; rejected operations remain persisted and can be resumed. |

Effective policy and readiness can be inspected at `GET /api/ai-automation`. Generated mappings, responsibilities, products, procurement decisions and branch merges still require human approval.

## Portfolio, imports, workers and working state

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `TAXONOMY_ANALYSIS_DRAFT_MAX_CHARACTERS` | `taxonomy.analysis-draft.max-characters` | `2000000`; minimum effective `10000` | Maximum serialized JSON characters in one workspace/repository/branch-scoped analysis draft. |
| `TAXONOMY_CONTEXT_MAX_HISTORY` | `taxonomy.context.max-history` | `50` | In-memory navigation-history entries retained for each active workspace state. |
| `TAXONOMY_PORTFOLIO_MAX_IMPORT_REQUIREMENTS` | `taxonomy.portfolio.max-import-requirements` | `100`, minimum `1` | Maximum requirements accepted by one reviewed import. |
| `TAXONOMY_PORTFOLIO_MAX_IMPORT_CHARACTERS` | `taxonomy.portfolio.max-import-characters` | `500000`, minimum `1` | Maximum total text characters in one reviewed import. |
| `TAXONOMY_PORTFOLIO_MAX_ANALYSIS_BATCH` | `taxonomy.portfolio.max-analysis-batch` | `100`, minimum `1` | Maximum requirements in one persisted portfolio analysis job. |
| `TAXONOMY_PORTFOLIO_ANALYSIS_CLAIM_TIMEOUT_SECONDS` | `taxonomy.portfolio.analysis-claim-timeout-seconds` | `900`, minimum effective `60` | Age after which an unfinished item claim can be recovered/retried. |
| `TAXONOMY_PORTFOLIO_ANALYSIS_WORKER_CONCURRENCY` | `taxonomy.portfolio.analysis-worker-concurrency` | `1`, minimum `1` | Parallel portfolio analysis worker threads; the optional `multiuser-analysis` profile defaults to `4`. Provider quotas and the shared live-admission limits still apply. |
| `TAXONOMY_PORTFOLIO_ANALYSIS_WORKER_QUEUE_CAPACITY` | `taxonomy.portfolio.analysis-worker-queue-capacity` | `100`, minimum effective `0` | In-memory dispatch queue. Persisted jobs survive rejection and can be resubmitted. |
| `TAXONOMY_PORTFOLIO_ANALYSIS_WORKER_SHUTDOWN_SECONDS` | `taxonomy.portfolio.analysis-worker-shutdown-seconds` | `30`, minimum effective `0` | Grace period for worker termination. |
| `TAXONOMY_PORTFOLIO_SNAPSHOT_STALE_AFTER_DAYS` | `taxonomy.portfolio.snapshot-stale-after-days` | `30`, minimum effective `1` | Age threshold used by portfolio stale-snapshot metrics; a snapshot for an old requirement version is stale regardless of age. |
| `TAXONOMY_PORTFOLIO_SNAPSHOT_PACKED_WRITES` | `taxonomy.portfolio.snapshot.packed-writes` | `false` | Allows v1 frames for eligible new analysis snapshots. Enable only after upgrading every reader of the same database. See the [rollout and rollback procedure](PROJECT_PORTFOLIO_OPERATIONS.md#packed-snapshot-storage-rollout-and-rollback). |

## Email analysis

See the [email intake setup guide](../de/MAIL_ANALYSIS.md) for the mailbox, SMTP and delivery configuration.

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `TAXONOMY_MAIL_ENABLED` | `taxonomy.mail.enabled` | `false` | Enables email intake, job processing and live status. |
| `TAXONOMY_MAIL_IMAP_POLL_ENABLED` | `taxonomy.mail.imap.poll-enabled` | `true` | Starts the mailbox listener. It uses IMAP IDLE when supported and otherwise checks the inbox at the configured poll interval. |
| `TAXONOMY_MAIL_QUEUE_DIRECTORY` | `taxonomy.mail.queue.directory` | `./data/mail-analysis` | Persistent directory owned by one coordinator. |
| `TAXONOMY_MAIL_QUEUE_CAPACITY` | `taxonomy.mail.queue.capacity` | `16` | Maximum number of waiting jobs. The delivery backlog has a separate limit equal to this value, with a minimum of one. When delivery is full, accepted jobs keep their waiting places until results are sent or expire. |
| `TAXONOMY_MAIL_QUEUE_RETENTION` | `taxonomy.mail.queue.retention` | `PT48H` | Retention period for completed job status and maximum retry window for pending deliveries. |
| `TAXONOMY_MAIL_QUEUE_LANGUAGE` | `taxonomy.mail.queue.language` | `de` | Analysis and document output language. |
| `TAXONOMY_MAIL_QUEUE_MAX_RESULT_BYTES` | `taxonomy.mail.queue.max-result-bytes` | `15000000` | Maximum total raw export size per job. |
| `TAXONOMY_REPORTING_VISIO_PDF_ENABLED` | `taxonomy.reporting.visio-pdf.enabled` | `false` | Enables decision tree PDF via LibreOffice. |

## Local security, administration and Keycloak

`ADMIN_PASSWORD` and `TAXONOMY_ADMIN_PASSWORD` are deliberately separate. The former is an additional token for sensitive Actuator/admin-token checks. The latter bootstraps the local `admin` account. When local authentication starts outside the production profile without `TAXONOMY_ADMIN_PASSWORD`, the application writes a one-time random bootstrap password to an owner-only temporary file, logs only its path, and requires the password to be changed. Local production login requires a unique value of at least 16 characters. The Keycloak production profile validates its OIDC credentials instead.

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `ADMIN_PASSWORD` | `admin.token` | empty | Optional `X-Admin-Token`/Bearer value for sensitive Actuator and legacy admin-token checks. Empty disables this extra token layer; it does not replace role-based login authorization. |
| `TAXONOMY_ADMIN_PASSWORD` | `taxonomy.admin-password` | required for local production login | Initial local administrator credential. An empty value in non-production causes Taxonomy to write a one-time random password to an owner-only temporary file and log only its path. |
| `TAXONOMY_BEARER_MAX_TOKEN_LENGTH` | `taxonomy.security.bearer.max-token-length` | `8192` | Maximum bearer token length in characters for Keycloak API authentication. Longer tokens are rejected before provider authentication. |
| `TAXONOMY_LOGIN_RATE_LIMIT` | `taxonomy.security.login-rate-limit.enabled` | `true` | Enables failed-login rate limiting by client address. |
| `TAXONOMY_LOGIN_MAX_ATTEMPTS` | `taxonomy.security.login-rate-limit.max-attempts` | `5` | Failed attempts allowed before lockout. |
| `TAXONOMY_LOGIN_LOCKOUT_SECONDS` | `taxonomy.security.login-rate-limit.lockout-seconds` | `300` | Lockout duration. |
| `TAXONOMY_REQUIRE_PASSWORD_CHANGE` | `taxonomy.security.require-password-change` | base `false`; production `true` | Marks new/reset local passwords as temporary and enforces the change page. |
| `TAXONOMY_SWAGGER_PUBLIC` | `taxonomy.security.swagger-public` | base `true`; production/Kubernetes `false` | When SpringDoc exists, controls whether its UI/API are public or require authentication. |
| `TAXONOMY_AUDIT_LOGGING` | `taxonomy.security.audit-logging` | base `false`; production/Kubernetes `true` | Logs authentication success/failure events. |
| `TAXONOMY_SECURITY_LOCAL_USERS_ENABLED` | `taxonomy.security.local-users-enabled` | base `true`; Keycloak `false` | Enables local user/role services. Do not override to true in Keycloak mode without a deliberate mixed-identity design. |
| `TAXONOMY_SECURITY_CHANGE_PASSWORD_ENABLED` | `taxonomy.security.change-password-enabled` | base `true`; Keycloak `false` | Enables the local password-change surface. Keycloak normally owns credentials. |
| `TAXONOMY_DIRECT_WORD_ENABLED` | `taxonomy.document-templates.direct-word-enabled` | base `true`; Keycloak `false` | Shows `ms-word:` direct-edit links. Enable only when Word can authenticate to the WebDAV endpoint. |
| `KEYCLOAK_CLIENT_ID` | OAuth2 client registration / resource-server audience | `taxonomy-app` | OIDC browser client ID and default required API access-token audience. Configure the same audience in the Keycloak access-token mapper. Override `spring.security.oauth2.resourceserver.jwt.audiences` for a distinct API audience. |
| `KEYCLOAK_CLIENT_SECRET` | OAuth2 client registration | empty | Confidential-client secret; provide through a secret store. |
| `KEYCLOAK_SWAGGER_CLIENT_ID` | `springdoc.swagger-ui.oauth.client-id` | `taxonomy-swagger` | Separate public client for Swagger Authorization Code with PKCE; the server client secret is not exposed to Swagger. |
| `TAXONOMY_KEYCLOAK_SWAGGER_AUTHORIZATION_URL` | `taxonomy.keycloak.swagger.authorization-url` | Issuer + `/protocol/openid-connect/auth` | Public OAuth authorization endpoint; override for other OIDC providers. |
| `TAXONOMY_KEYCLOAK_SWAGGER_TOKEN_URL` | `taxonomy.keycloak.swagger.token-url` | Issuer + `/protocol/openid-connect/token` | Public token endpoint for the documented Authorization Code and Client Credentials flows. |
| `KEYCLOAK_ISSUER_URI` | OAuth2 client and resource-server issuer | local realm URI | Public issuer URI used for discovery and token validation. |
| `KEYCLOAK_JWK_SET_URI` | resource-server JWK endpoint | local realm certificates URI | Explicit key endpoint, useful when internal and public Keycloak routes differ. |
| `KEYCLOAK_ADMIN_URL` | `taxonomy.keycloak.admin-console-url` | `http://localhost:8180` | Base URL used for account-console redirects. |
| `KEYCLOAK_REALM` | `taxonomy.keycloak.realm` | `taxonomy` | Realm segment used by account-console redirects. |
| `TAXONOMY_KEYCLOAK_PRINCIPAL_MODE` | `taxonomy.keycloak.principal-mode` | `LEGACY` | `LEGACY` preserves existing OIDC ownership; `STABLE` explicitly enables issuer/subject identities and is required for portable backups. Existing installations must keep `LEGACY` until verified owner migration is delivered; do not toggle modes after data is created. |
| `TAXONOMY_KEYCLOAK_ROLE_CLAIM_PATH` | `taxonomy.keycloak.role-claim-path` | `realm_access.roles` | Dot-separated JWT/OIDC claim path. Values are filtered to `ROLE_READER`, `ROLE_USER` (analyst), `ROLE_ARCHITECT` and `ROLE_ADMIN`; no configurable prefix transformation exists. Bearer calls additionally require the operation's scopes. |

## DSL, repositories and external Git

The first six settings below initialise repository-backed preferences. The `taxonomy.dsl.remote-*` connection is the historic DSL replication mechanism. External canonical repository credentials are deployment-only secrets read at call time and are not persisted in the Taxonomy database.

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `TAXONOMY_DSL_DEFAULT_BRANCH` | `taxonomy.dsl.default-branch` | `draft` | Initial branch preference for DSL work. |
| `TAXONOMY_DSL_PROJECT_NAME` | `taxonomy.dsl.project-name` | `Taxonomy Architecture` | Project name in DSL/export metadata. |
| `TAXONOMY_DSL_AUTO_SAVE_INTERVAL` | `taxonomy.dsl.auto-save-interval` | `0` | Auto-commit interval in seconds; `0` disables it. |
| `TAXONOMY_DSL_REMOTE_URL` | `taxonomy.dsl.remote-url` | empty | Optional remote used by the historic DSL replication settings. |
| `TAXONOMY_DSL_REMOTE_TOKEN` | `taxonomy.dsl.remote-token` | empty | Token for the DSL remote. Treat as a secret even though the preferences API masks it. |
| `TAXONOMY_DSL_REMOTE_PUSH_ON_COMMIT` | `taxonomy.dsl.remote-push-on-commit` | `false` | Pushes after each DSL commit when a remote is configured. |
| `TAXONOMY_EXTERNAL_GIT_USERNAME` | direct deployment credential | `oauth2` | Username supplied to the administrator-configured canonical external repository. |
| `TAXONOMY_EXTERNAL_GIT_TOKEN` | direct deployment credential | empty | Write-only token for fetch/push; never persist or log it. |
| `TAXONOMY_INTEGRATIONS_REMOTES` | `taxonomy.integrations.remotes` | empty map | Administrator-owned OSLC endpoint profiles. Configure the structured map through YAML or `SPRING_APPLICATION_JSON`; a single scalar environment value cannot describe a profile. Each profile binds repository, organization, origin/path and an environment credential reference. See [standards interoperability](../features/standards-interoperability.md). |
| `TAXONOMY_INVENTORY_PROFILES` | `taxonomy.inventory.profiles` | empty map | Operator-approved inventory source profiles. Configure the structured map through YAML or `SPRING_APPLICATION_JSON`; a single scalar environment value cannot describe a profile. Each profile binds repository, organization, approved principals, selected source IDs, projections, read budgets and environment references for credentials. Only explicitly selected authorized profiles can read a source; restored evidence does not activate grants. See [inventory comparison](https://github.com/carstenartur/Taxonomy/blob/main/docs/features/inventory-comparison.md). |

## Input, architecture, export and document limits

The general architecture limit below applies to all persisted portfolio analyses. The Copilot/Autopilot-specific limit cannot effectively exceed it. Byte values use binary multiples.

| Variable | Spring property / scope | Default | Meaning |
|---|---|---|---|
| `TAXONOMY_LIMITS_MAX_BUSINESS_TEXT` | repository-backed preference `taxonomy.limits.max-business-text` | `5000` characters | Maximum ordinary business-requirement input length. |
| `TAXONOMY_LIMITS_MAX_ARCHITECTURE_NODES` | repository-backed preference and portfolio operator limit `taxonomy.limits.max-architecture-nodes` | `50` | General maximum architecture-view node count and upper bound accepted by portfolio analysis requests. |
| `TAXONOMY_LIMITS_MAX_EXPORT_NODES` | repository-backed preference `taxonomy.limits.max-export-nodes` | `200` | Maximum node count in bounded exports. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_UPLOAD_BYTES` | `taxonomy.limits.document.max-upload-bytes` | `52428800` (50 MiB) | Maximum uploaded document size. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_PDF_PAGES` | `taxonomy.limits.document.max-pdf-pages` | `500` | Maximum PDF pages processed. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_EXTRACTED_CHARACTERS` | `taxonomy.limits.document.max-extracted-characters` | `1000000` | Maximum characters retained after extraction. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_CANDIDATES` | `taxonomy.limits.document.max-candidates` | `2000` | Maximum provenance/candidate records produced from one document. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_LLM_CHARACTERS` | `taxonomy.limits.document.max-llm-characters` | `200000` | Maximum extracted characters sent to the LLM stage. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_DOCX_ENTRY_BYTES` | `taxonomy.limits.document.max-docx-entry-bytes` | `67108864` (64 MiB) | Maximum expanded size of one DOCX ZIP entry. |
| `TAXONOMY_LIMITS_DOCUMENT_MAX_DOCX_TEXT_BYTES` | `taxonomy.limits.document.max-docx-text-bytes` | `134217728` (128 MiB) | Maximum aggregate expanded DOCX text/XML bytes. |
| `TAXONOMY_LIMITS_DOCUMENT_MIN_DOCX_INFLATE_RATIO` | `taxonomy.limits.document.min-docx-inflate-ratio` | `0.01` | Minimum compressed-to-expanded ratio accepted by the DOCX zip-bomb guard. |
| `TAXONOMY_DIAGRAM_POLICY` | repository-backed preference `taxonomy.diagram.policy` | `defaultImpact` | Diagram selection policy: `defaultImpact`, `leafOnly`, `clustering` or `trace`. |

## Deployment examples

### Manual Copilot with a cloud provider

```bash
LLM_PROVIDER=GEMINI
GEMINI_API_KEY=secret
TAXONOMY_AI_COPILOT_PROFILE=FULL
TAXONOMY_AI_COPILOT_VERIFICATION_PASSES=1
TAXONOMY_AI_AUTOPILOT_MAX_ARCHITECTURE_NODES=50
TAXONOMY_LIMITS_MAX_ARCHITECTURE_NODES=50
```

### Unattended Autopilot with an explicitly unmetered custom endpoint

```bash
LLM_PROVIDER=CUSTOM_OPENAI
CUSTOM_LLM_URL=https://llm.example.internal/v1/chat/completions
CUSTOM_LLM_MODEL=architecture-model
TAXONOMY_AI_COST_POLICY=UNMETERED
TAXONOMY_AI_AUTOPILOT_ENABLED=true
TAXONOMY_AI_AUTOPILOT_PROVIDER=CUSTOM_OPENAI
```

For Docker Compose, copy `.env.example` to `.env`; the production Compose service forwards that file into the application container. For Helm, put non-secret values under `config`, credentials in the referenced Secret, and use `extraEnv` only for settings not promoted into the chart's default values.
The server certificate and hostname must be trusted by the application. An
HTTP URL for another container or Pod does not pass guided Helm/native setup;
only an explicitly local loopback endpoint may use HTTP there.

## Disk-backed local analysis (`hsqldb-file`)

Select `SPRING_PROFILES_ACTIVE=hsqldb-file` instead of `hsqldb`. Both HSQLDB and
Lucene then use files; application DDL defaults to `update`, while the JGit library
keeps ownership of its released migrations. Do not combine two database profiles.

| Environment variable | Default | Purpose |
|---|---|---|
| `TAXONOMY_HSQLDB_FILE_PATH` | `./data/taxonomydb` | Writable database file prefix; use a persistent volume in containers. |
| `TAXONOMY_HSQLDB_CACHE_SIZE_KB` | `4096` | Cached-table serialized-data cache budget in KiB; not a total JVM memory limit. |
| `TAXONOMY_HSQLDB_CACHE_ROWS` | `10000` | Maximum cached table rows. |

`TAXONOMY_DATASOURCE_URL` can still override the full URL. The defaults select
`CACHED` tables and disable delayed log synchronization. Existing `MEMORY` tables
are not converted automatically. Export needed in-memory data **before shutdown**;
switching profiles does not migrate it. Back up persistent data before schema or
table-type migration. Never use `TAXONOMY_DDL_AUTO=create` against retained data.

`TAXONOMY_SEARCH_DIRECTORY_TYPE` defaults to `local-filesystem` in this profile;
`TAXONOMY_SEARCH_DIRECTORY_ROOT` defaults to `./data/lucene-index`. Filesystem
backing reduces heap residency but is not a guarantee against out-of-memory errors.

## Live analysis runtime / Laufzeit der Live-Analyse

| Environment variable | Spring property | Default |
|---|---|---|
| `TAXONOMY_ANALYSIS_RUNTIME_WARNING_PERCENT` | `taxonomy.analysis.runtime.warning-percent` | `80` |
| `TAXONOMY_ANALYSIS_RUNTIME_STOP_PERCENT` | `taxonomy.analysis.runtime.stop-percent` | `92` |
| `TAXONOMY_ANALYSIS_RUNTIME_MINIMUM_HEADROOM_MB` | `taxonomy.analysis.runtime.minimum-headroom-mb` | `16` |
| `TAXONOMY_ANALYSIS_RUNTIME_PRESSURE_SECONDS` | `taxonomy.analysis.runtime.pressure-seconds` | `5` |
| `TAXONOMY_ANALYSIS_RUNTIME_MAXIMUM_DURATION_SECONDS` | `taxonomy.analysis.runtime.maximum-duration-seconds` | `1800` |

Warning < stop <= 98 percent; at least 1 MiB reserve; nonnegative pressure grace; positive deadline. Limits are checked cooperatively before calls and during rate-limit/retry waits. In-flight HTTP calls retain their configured timeout. Neither native memory nor one large allocation can be guaranteed safe by a heap sample. Completed scores are retained when the next step is stopped. Live telemetry is process-local, owner/workspace/repository/branch-scoped, uses the configurable execution and waiting limits above, with 10-minute terminal retention, 32 call previews and 8192 score entries. Preview text is limited to 8192 characters per prompt/response and loaded separately; omitted entries are counted. Durable portfolio jobs and semantic history remain separate and unchanged.

Artemis cluster operations retain their payload and up to 1,000 progress events for 30 days after their last durable update. An inactive operation then becomes a scoped expiry marker for 90 more days. Within this window, status, result recovery and replay of the operation return HTTP 410 and `ANALYSIS_EXPIRED`. Each minute the coordinator processes up to 64 operations. The marker contains the original source identity, scope, revision and retention times. Saved portfolio snapshots have their own lifecycle.

Each local execution claim in the resumable assessment journal lasts for the configured maximum analysis duration plus a five-minute settlement window, starting at admission. The default of 1800 seconds retains the existing 35-minute claim; longer or shorter configured analysis limits are reflected in that claim. Checkpoints do not extend its fixed deadline. Expiry, cancellation and a successor claim token still fence superseded work; an uncertain provider request is never retried automatically.

### Streaming transport lifetime

The legacy SSE connection has no independent servlet timeout. The configured analysis deadline starts when the operation is reserved and includes executor-queue time; the worker emits the terminal result and closes the connection. Local client disconnects still cancel the worker. In Artemis mode, disconnecting detaches the observer after durable admission; cancellation uses the explicit operation endpoint. Provider HTTP timeouts remain unchanged. Intermediary/proxy timeouts can still disconnect the transport; recover the retained operation instead of starting another analysis.

## Clustered analysis transport (opt-in)

| Environment variable | Spring property | Default | Description |
|---|---|---|---|
| `TAXONOMY_ANALYSIS_RUNTIME_ROLE` | `taxonomy.analysis.runtime-role` | `all` | `all` retains combined web/worker behavior; `coordinator` serves web and coordinates durable tasks; `worker` consumes configured roots without global catalogue initialization. Separate roles require Artemis. |
| `TAXONOMY_ANALYSIS_TRANSPORT_MODE` | `taxonomy.analysis.transport.mode` | `local` | `local` keeps analysis in-process (default, no broker). `artemis` enables the external Apache Artemis task transport. Any other value fails startup. |
| `TAXONOMY_ANALYSIS_PROVIDER_PERMITS_ENABLED` | `taxonomy.analysis.provider-permits.enabled` | `false` | Enables cluster-wide concurrency permits for physical provider requests. Requires `artemis` mode, explicit provider-group mappings and provisioned permit queues. |
| `TAXONOMY_ANALYSIS_PROVIDER_QUOTAS_ENABLED` | `taxonomy.analysis.provider-quotas.enabled` | `false` | Opts in to shared durable RPM/TPM/RPD limits and provider cooldowns. Requires `artemis` mode, explicit provider/credential groups and policies, and separately provisioned quota-state queues; runtime does not seed or refill them. |
| `TAXONOMY_ANALYSIS_ARTEMIS_BROKER_URL` | `taxonomy.analysis.artemis.broker-url` | empty | Required in `artemis` mode. `tcp://` (or a failover list `(tcp://a,tcp://b)?ha=true`) or `vm://`. Never logged or shown in health output. |
| `TAXONOMY_ANALYSIS_ARTEMIS_USER` | `taxonomy.analysis.artemis.user` | empty | Broker user; supply through a secret. |
| `TAXONOMY_ANALYSIS_ARTEMIS_PASSWORD` | `taxonomy.analysis.artemis.password` | empty | Broker password; supply through a secret, never through images or committed files. |
| `TAXONOMY_ANALYSIS_ARTEMIS_REQUIRE_TLS` | `taxonomy.analysis.artemis.require-tls` | `true` | A `tcp://` URL must contain `sslEnabled=true`; plaintext fails startup. Set `false` only for an isolated network or local tests. |
| `TAXONOMY_ANALYSIS_ARTEMIS_RETRY_INTERVAL_MS` | `taxonomy.analysis.artemis.retry-interval-ms` | `1000` | Initial reconnect interval (100–60000 ms), doubled up to 30 s. Reconnect attempts are unlimited and never block startup. |
| `TAXONOMY_ANALYSIS_ARTEMIS_CALL_TIMEOUT_MS` | `taxonomy.analysis.artemis.call-timeout-ms` | `30000` | Maximum wait for a broker acknowledgement (1000–300000 ms). An unacknowledged send leaves the task `WAITING_FOR_BROKER`. |
| `TAXONOMY_ANALYSIS_ARTEMIS_DESTINATION_PREFIX` | `taxonomy.analysis.artemis.destination-prefix` | `taxonomy.analysis` | Lower-case dotted prefix of all analysis queues and addresses. |
| `TAXONOMY_ANALYSIS_WORKER_ENABLED` | `taxonomy.analysis.worker.enabled` | `true` | Whether this instance consumes task queues; a coordinator never consumes worker queues. |
| `TAXONOMY_ANALYSIS_WORKER_SHARDS` | `taxonomy.analysis.worker.shards` | empty (all eight roots) | Comma-separated catalogue roots this worker consumes, e.g. `CP,IP`. Unknown or duplicate roots fail startup. Workers fail closed for unavailable roots and exact source snapshots. Shared relation preparation is consumed by `all`/`coordinator` roles, independently of root worker queues. |
| `TAXONOMY_ANALYSIS_WORKER_CONSUMERS_PER_SHARD` | `taxonomy.analysis.worker.consumers-per-shard` | `1` | Concurrent consumers per configured queue (1–64). |
| `TAXONOMY_ANALYSIS_DISPATCH_RECOVERY_BATCH` | `taxonomy.analysis.dispatch.recovery-batch` | `200` | Dispatch intents read per recovery page. |
| `TAXONOMY_ANALYSIS_DISPATCH_RECOVERY_LIMIT` | `taxonomy.analysis.dispatch.recovery-limit` | `5000` | Maximum intents one recovery run republishes; the rest wait for the next trigger. |

Artemis mode dispatches selected-root and relation tasks through durable queues;
local mode remains the compatibility default. Dispatch intents are written in the
operation's database transaction and published after commit. Recovery runs on
startup/reconnection or the administrator endpoint
`POST /api/admin/analysis/dispatch/repair`, without fixed-rate database polling.
The Helm profile keeps `analysisBroker` outside web readiness and includes it in
worker readiness; broker connectivity does not prove provider availability.

Provider concurrency permits are an independent explicit opt-in:

| Spring property | Default | Description |
|---|---|---|
| `taxonomy.analysis.provider-permits.enabled` | `false` | Use durable broker tokens before each physical HTTP attempt in Artemis mode. |
| `taxonomy.analysis.provider-permits.destination-prefix` | `taxonomy.analysis.provider-permits` | Queue prefix; append the configured quota group. |
| `taxonomy.analysis.provider-permits.maximum-wait-ms` | `120000` | Maximum cancellable wait for a concurrency token. |
| `taxonomy.analysis.provider-permits.provider-groups.<provider>` | empty | Explicit quota-group mapping, e.g. `openai=shared-openai` and `custom-openai=shared-openai`. |

Provision new permit queues once with the separate provisioner; applications do
not seed capacity on startup. Existing local RPM/TPM/RPD behavior remains separate
from cluster concurrency. For TLS Secret mounts, external broker HA, exact queue
names, DLQ/expiry, Hawtio administration and Helm worker scaling see
[External Artemis operations](OPERATIONS_GUIDE.md#external-artemis-analysis-operations).


### Cluster-wide physical-attempt rate quotas

Enable `taxonomy.analysis.provider-quotas.enabled=true` only with the Artemis transport. Each explicitly mapped credential/account group owns one durable state message in an exclusive durable ANYCAST queue. These settings do not infer sharing from a URL, provider name or API key. Unmapped physical providers fail closed while this feature is enabled; local ONNX and recording replay use no HTTP quota.

| Spring property | Default | Contract |
| --- | --- | --- |
| `taxonomy.analysis.provider-quotas.destination-prefix` | `taxonomy.analysis.provider-quotas` | Exact durable ANYCAST queue prefix; administrative provisioning uses the same prefix. |
| `taxonomy.analysis.provider-quotas.maximum-wait-ms` | `120000` | Bounded cancellable acquisition of the short ledger transaction. Existing overall provider-admission limits still apply. |
| `taxonomy.analysis.provider-quotas.provider-groups.<provider>` | none | Required explicit credential/account-group map, e.g. `openai=shared-openai`. |
| `taxonomy.analysis.provider-quotas.groups.<group>.rpm` | `0` | Permanent physical-attempt debits in a conservative rolling 60-second window; zero disables this dimension. |
| `taxonomy.analysis.provider-quotas.groups.<group>.rpd` | `0` | Permanent physical-attempt debits in a conservative rolling 24-hour window; this is stricter than calendar-day reset. |
| `taxonomy.analysis.provider-quotas.groups.<group>.tpm` | `0` | Conservative minute token reservations. Active TPM rejects transports lacking a demonstrated complete-input bound and real complete-output cap. The explicit OpenAI Responses snapshot adapter below is supported; other built-in/contributed transports send zero HTTP under active TPM. |
| `taxonomy.analysis.provider-quotas.groups.<group>.input-upper-bound` | `0` | Required only for a demonstrated TPM adapter; complete compiled input includes all catalogue/system/role/tool framing. A character-based estimate is insufficient. |
| `taxonomy.analysis.provider-quotas.groups.<group>.output-cap` | `0` | Required real wire cap, including reasoning and visible output, for a demonstrated TPM adapter. |
| `taxonomy.analysis.provider-quotas.groups.<group>.token-adapter` | none | Required versioned supported token contract when TPM is active. Merely naming a contract does not make a transport support it. |
| `taxonomy.analysis.provider-quotas.groups.<group>.clock-skew-millis` | `1000` | Operational maximum absolute UTC clock error for every participating node/broker. Windows/cooldowns retain an additional twice this allowance. |
| `taxonomy.analysis.provider-quotas.groups.<group>.maximum-reservations` | `20000` | Bounded ledger capacity, valid 1..20000. A group with RPD retains all attempts for a full day, so capacity must cover intended daily admission. Exhaustion fails closed. |

Policy/group coverage is exact, and unknown group limit keys are rejected. Keep every role and the admin provisioner on the same limits, clock bound, capacity and token-adapter version. Do not change a live group policy by editing worker settings alone: policy fingerprints deliberately reject mismatched retained state. Stop admission and reconcile remaining budgets with the provider before a reviewed migration. [Operator procedure](OPERATIONS_GUIDE.md#cluster-wide-physical-attempt-rate-quotas).


#### Exact OpenAI Responses token contract

Only `token-adapter=openai.responses.gpt-4o-mini-2024-07-18.v1` is supported with the built-in `openai` provider, its default configured `gpt-4o-mini` alias and endpoint. The opt-in adapter sends the pinned `gpt-4o-mini-2024-07-18` snapshot to Responses. It sends the complete stateless authored prompt to the server-side input counter, checks the configured complete input bound, then sends identical model/input with `truncation:"disabled"` and the actual `max_output_tokens` cap. Output cap must be at most 16384; input bound plus output cap must be at most 128000. No character/token ratio or assumed framing constant is used.

Every count attempt consumes a full durable request/token reservation and remains UNKNOWN until expiry. Generation needs a separate full reservation. Allow at least two attempts and two complete reservations for one fresh logical call; retries add further attempts. The contract bounds actual inference tokens and does not promise that OpenAI's estimated rate-limit accounting will avoid 429s. TPM-off keeps the existing Chat Completions request and frozen identity. [Wire contract and bounded transport](OPERATIONS_GUIDE.md#supported-openai-responses-tpm-adapter).
