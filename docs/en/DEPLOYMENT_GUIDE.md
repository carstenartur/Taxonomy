# Taxonomy Architecture Analyzer — Deployment Guide

First-time Artemis installation: [end-to-end Kubernetes setup (German)](../de/ARTEMIS_SETUP.md), including a persistent external broker and a single all-root worker.

Clustered analysis with external Artemis: [deployment, TLS/Secrets, worker scaling, HA and administration](OPERATIONS_GUIDE.md#external-artemis-analysis-operations).

This guide describes supported deployment modes and their persistence, security and network characteristics. Commands labelled **local only** must not be used as internet-facing production deployments.

## Deployment modes

| Mode | Intended use | Persistence | Recommended? |
|---|---|---|---|
| Local Maven / `docker run -p 8080` | Development and evaluation | In-memory by default | Local only |
| `docker-compose.prod.yml` | Small controlled production installation | File-backed HSQLDB and filesystem Lucene under `/app/data` | Supported baseline |
| Production profile + PostgreSQL | Multi-user or business-critical production | Released database migrations plus persistent Lucene storage | Recommended |
| SQL Server / Oracle profiles | Compatibility evaluation | External test database | Production migration, restart and restore contract pending |
| Render Free | Public demonstration | Ephemeral; state resets across deploys | Demo only |

## 1. Local development and evaluation

```bash
git clone https://github.com/carstenartur/Taxonomy.git
cd Taxonomy
./mvnw -pl taxonomy-app -am package -DskipTests
java -Dloader.path=taxonomy-app/target/features -jar taxonomy-app/target/taxonomy-app-*.jar --taxonomy.plugins.directory=taxonomy-app/target/plugins
```

Or run the published image:

```bash
export TAXONOMY_ADMIN_PASSWORD="${TAXONOMY_ADMIN_PASSWORD:-$(openssl rand -hex 24)}"
docker run --rm -p 127.0.0.1:8080:8080 -e TAXONOMY_ADMIN_PASSWORD ghcr.io/carstenartur/taxonomy:latest
```

Open `http://localhost:8080`. Sign in as `admin` with the supplied password. This local container serves HTTP on loopback and stores its database in memory.

## 2. Production baseline: Docker Compose with Caddy

The repository provides `docker-compose.prod.yml` with:

- Caddy TLS termination on ports 80/443;
- application port 8080 exposed only on the Docker network;
- a required non-default administrator password;
- file-backed HSQLDB;
- filesystem-backed Lucene index;
- persistent application and DJL model-cache volumes;
- Swagger restricted;
- audit logging and first-login password-change policy enabled;
- runtime embedding-model download disabled unless explicitly enabled.

### Configure

```bash
cp .env.example .env
```

Set at least:

```dotenv
DOMAIN=taxonomy.example.com
TAXONOMY_ADMIN_PASSWORD=<long-random-password>
```

Choose a provider. Example cloud provider:

```dotenv
LLM_PROVIDER=GEMINI
GEMINI_API_KEY=<secret>
```

Local execution:

```dotenv
LLM_PROVIDER=LOCAL_ONNX
TAXONOMY_EMBEDDING_ENABLED=true
TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD=false
TAXONOMY_EMBEDDING_MODEL_PROFILE=MULTILINGUAL_MINILM_L12
TAXONOMY_EMBEDDING_MODEL_DIR=/models/multilingual-minilm
```

Provision and verify the mounted bundle using the [pinned model provisioning guide](../testing/multilingual-model-provisioning.md). Selecting `LOCAL_ONNX` alone does not enable embeddings.

For controlled or network-isolated environments, mount the model directory read-only and verify its revision and checksum.

### Start

```bash
docker compose -f docker-compose.prod.yml up -d --build
```

### Verify persistence

```bash
# 1. Create a user, workspace and architecture change through the application.
# 2. Recreate only the application container.
docker compose -f docker-compose.prod.yml up -d --force-recreate taxonomy
# 3. Log in and verify the user, workspace, Git history and change still exist.
```

The supplied embedded baseline uses:

```text
jdbc:hsqldb:file:/app/data/taxonomydb;hsqldb.default_table_type=cached;hsqldb.write_delay_millis=0;shutdown=true
TAXONOMY_DDL_AUTO=update
TAXONOMY_SEARCH_DIRECTORY_TYPE=local-filesystem
TAXONOMY_SEARCH_DIRECTORY_ROOT=/app/data/lucene-index
```

The `taxonomy-data` volume therefore contains persistent database and search-index files. Back it up together with deployment secrets and configuration.

## 3. Recommended production: external database

For multi-user or business-critical use, activate the hardened production profile plus a database profile:

```text
SPRING_PROFILES_ACTIVE=production,postgres
```

`mssql` and `oracle` profiles also configure JDBC and Hibernate, but their
released migration, upgrade and restore contracts are not qualified for
production. The example Compose files for them are evaluation fixtures.

Example environment:

```dotenv
SPRING_PROFILES_ACTIVE=production,postgres
TAXONOMY_DATASOURCE_URL=jdbc:postgresql://db.example.internal:5432/taxonomy
SPRING_DATASOURCE_USERNAME=taxonomy
SPRING_DATASOURCE_PASSWORD=<secret>
TAXONOMY_ADMIN_PASSWORD=<long-random-password>
TAXONOMY_DDL_AUTO=validate
TAXONOMY_SEARCH_DIRECTORY_TYPE=local-filesystem
TAXONOMY_SEARCH_DIRECTORY_ROOT=/app/data/lucene-index
```

See [Database Setup](DATABASE_SETUP.md) for driver and integration-test details.

### Schema management

The generic `production` profile retains `ddl-auto=update` for the file-backed
HSQLDB Compose baseline. With PostgreSQL, use `TAXONOMY_DDL_AUTO=validate`:
the released JGit Core and Taxonomy application Flyway migrations run at
startup before Hibernate validates the schema. Back up and test a restore
before upgrading. A profile switch never migrates data from HSQLDB to
PostgreSQL; see [Database Setup](DATABASE_SETUP.md#moving-from-hsqldb-to-postgresql).

## 4. Authentication and authorization

Form-login mode creates an initial `admin` account only when none exists. The password comes from `TAXONOMY_ADMIN_PASSWORD`.

Production requirements:

- never use `admin` as the password;
- enable `TAXONOMY_REQUIRE_PASSWORD_CHANGE=true`;
- keep login rate limiting and audit logging enabled;
- assign READER, USER (Analyst), ARCHITECT and ADMIN independently. ADMIN alone grants technical administration. See the [role and scope matrix](SECURITY.md#roles-and-permissions).
- use Keycloak/OIDC for centralized enterprise identity where available.

Administrative diagnostics, prompts, logs and preferences are authorized by `ROLE_ADMIN`. There is no separate shared admin-panel password.

Browser sessions retain CSRF protection for state-changing API calls. Explicit Basic/Bearer API clients are treated as stateless.

## 5. HTTPS and reverse proxy

`docker-compose.prod.yml` uses the included Caddyfile. Caddy obtains and renews certificates automatically when `DOMAIN` resolves to the host.

The Compose stack sets `SERVER_FORWARD_HEADERS_STRATEGY=native` so Tomcat can use the public HTTPS scheme supplied by Caddy for saved login redirects, session cookies and HSTS. Only Caddy publishes host ports.

The application must not be published directly on port 8080. When using another proxy, forward at least:

- `Host`
- `X-Forwarded-Proto`
- `X-Forwarded-For`
- `X-Forwarded-Host`

Apply HSTS only on HTTPS deployments. Add an organization-approved Content Security Policy after all browser dependencies are served from approved origins.

## 6. Health, readiness and monitoring

Use:

| Endpoint | Purpose | Exposure |
|---|---|---|
| `/actuator/health/liveness` | process liveness | platform/internal |
| `/actuator/health/readiness` | traffic readiness | platform/internal |
| `/actuator/prometheus` | metrics | monitoring network only |
| `/api/status/startup` | detailed UI startup state | authenticated application use |

The production Compose health check uses `/actuator/health/readiness`.

For a Rancher workload managed directly through its image and environment, use the
[existing-workload patch and storage guide](../../deploy/rancher/README.md).
Updating an image does not apply the repository's Helm templates. Configure both
startup and liveness probes against `/actuator/health/liveness`, and web readiness
against `/actuator/health/readiness`. Add `/taxonomy` to those direct pod paths only
when the application has a real `SERVER_SERVLET_CONTEXT_PATH=/taxonomy`; an
Ingress that strips the public prefix still requires unprefixed pod probes.

Web readiness means the login, application shell and startup status can receive
traffic. Catalogue/search readiness is separate: inspect authenticated
`/api/status/startup` and perform a representative search. Slow initialization or
optional embeddings must not trigger a liveness restart loop. Keep filesystem
Lucene indexes on a retained PVC with one writer and `Recreate`; branch graph
vector archives require the persistent application database.

Monitor:

- readiness and initialization failures;
- JVM heap and native memory;
- authentication failures and lockouts;
- LLM error/rate-limit rates;
- database/storage capacity;
- failed Git/workspace operations;
- model-download attempts in controlled environments.

## 7. Backup and recovery

At minimum back up:

- the production database or `/app/data/taxonomydb*` for embedded HSQLDB;
- JGit data stored through the configured database backend;
- uploaded source/provenance content where applicable;
- external Git remotes if used;
- configuration and secret references;
- a consistent filesystem Lucene snapshot when enabled; a general full-index
  rebuild on startup is not guaranteed.

A backup is not accepted until it has been restored on a separate instance and the following have been verified:

- login and roles;
- workspace list;
- DSL history and branches;
- accepted/rejected hypotheses and relations;
- search availability;
- representative export.

## 8. Render.com

Render delivery is disabled in the [delivery workflow](../../.github/workflows/delivery.yml). For a manually configured Render service, set the health check path to `/actuator/health/readiness`. The `/api/status/startup` path in the example blueprint requires an authenticated user. The free configuration has the following limits:

- no persistent disk;
- in-memory HSQLDB and heap index;
- state may reset on redeploy or sleep/restart;
- embedding is normally disabled to fit memory constraints.

Do not describe Render Free as a persistent collaborative deployment. For persistent Render use, select a paid plan with disk or an external database and configure the production persistence variables.

Recommended demo variables:

```text
TAXONOMY_INIT_ASYNC=true
TAXONOMY_EMBEDDING_ENABLED=false
TAXONOMY_ADMIN_PASSWORD=<secret>
TAXONOMY_REQUIRE_PASSWORD_CHANGE=true
TAXONOMY_SWAGGER_PUBLIC=false
```

## 9. Local and network-isolated AI

`LLM_PROVIDER=LOCAL_ONNX` avoids a cloud LLM request, but that setting alone does not prove full network isolation.

A network-isolated deployment must additionally verify:

- the embedding/model files are preloaded and checksummed;
- runtime downloads are disabled;
- browser libraries are served from approved local resources;
- no external fonts, analytics, CDN calls or API endpoints remain;
- the container is tested with outbound network access blocked.

Until that test passes, describe the capability as **local AI execution**, not as fully air-gapped operation.

## 10. Release and supply-chain verification

For each deployment record:

- Git commit and release tag;
- container digest, not only a mutable tag;
- CycloneDX SBOM;
- vulnerability-scan report;
- model revision and checksum;
- Zenodo DOI where an archived research release is used.

`taxonomy-vex.json` is currently SBOM companion metadata with assessment status `not-assessed`. It is not a vulnerability scan or an exploitability statement.

## 11. Go-live verification

Complete [Deployment Checklist](DEPLOYMENT_CHECKLIST.md), including:

1. persistence across container recreation;
2. backup restore;
3. role and CSRF tests;
4. authenticated axe audit and manual accessibility checks;
5. real analysis and export;
6. workspace-specific hypothesis/DSL versioning;
7. monitoring and incident-response ownership.

## Optional features and external plugins

The release archive `taxonomy-<version>-distribution.tar.gz` contains `app.jar`, `features/`
(six feature JARs) and `plugins/` (the independently built Mermaid adapter). Copy
all three together. A lone host JAR intentionally provides only the fixed core.
Docker and native packages include these six features and Mermaid. Operators install the optional [Sparx](../../plugins/taxonomy-sparx-plugin/README.md), [LeanIX](../../plugins/taxonomy-leanix-plugin/README.md) and [Alfabet](../../plugins/taxonomy-alfabet-plugin/README.md) plugins separately. Native launchers resolve both directories relative to the installation.
Download the distribution and its matching checksum from the [release page](https://github.com/carstenartur/Taxonomy/releases). Set `taxonomy_version` to the downloaded version (without the leading `v`). Run these commands in the download directory.

```sh
: "${taxonomy_version:?Set taxonomy_version to the downloaded version}"
sha256sum --check "taxonomy-${taxonomy_version}-distribution.tar.gz.sha256" &&
  tar -xzf "taxonomy-${taxonomy_version}-distribution.tar.gz" &&
  cd "taxonomy-${taxonomy_version}" &&
  sha256sum --check SHA256SUMS &&
  java -jar app.jar
```

For a source build, run these commands from the repository root after `./mvnw package`.
The version is read from the checkout so both release and development builds use the
actual Maven artifact name:

```sh
taxonomy_version=$(./mvnw -q -DforceStdout help:evaluate -Dexpression=project.version)
cd taxonomy-app/target
java -Dloader.path=features -Dtaxonomy.plugins.directory=plugins -jar "taxonomy-app-${taxonomy_version}.jar"
```

Startup features are `templates`, `architecture`, `reporting`, `analysis`, `portfolio`
and `interop`. Reporting requires templates; analysis requires architecture;
portfolio requires analysis, architecture and reporting. Stop every affected instance
before changing its feature directory. Keep the host and feature versions identical.
Invalid or duplicate assemblies fail before database initialization. Removing a JAR
never authorizes deleting its tables or Git history; retain a restorable database and
artifact backup and reinstall the same artifacts to regain the feature. Schema changes
are not undone by reinstalling an older JAR.

External plugins are trusted Java code installed by the operator in the configured
local directory. There is no remote URL or upload installation endpoint. Keep exact
JARs and SHA-256 digests with the configuration. Startup providers require an explicit
non-secret `taxonomy.llm.providers.<id>.configuration-revision`; change it whenever
provider configuration or credential selection changes. Durable jobs retain their
provider, artifact/version/digest and configuration revision. A missing or changed
binding stops the job before a provider call or quota consumption; it never selects
another provider. Upgrade all cluster workers before admitting the new job format.

Runtime activation is disabled by default. Only in a single-instance installation,
set `taxonomy.plugins.dynamic.enabled=true` to allow ADMIN, CSRF-protected activation
of locally installed DYNAMIC export/renderer plugins at `/api/admin/plugins`.
Stateful features and providers remain startup-only. A draining plugin rejects new
calls; admitted calls finish against the old artifact, and an HTTP 202 drain result
means resources are still in use. Clustered installations reject these operations.
The authenticated `/api/capabilities` response drives available host-owned UI controls.

Complete backups require every data-owning feature. Capture and restore use an
explicit immutable prerequisite inventory from the preflight feature set and startup
plugin catalog; callers constructing a backup coordinator or archive reader must
supply it. Manifests record artifact/version/SHA-256 requirements; restore validates
these before giving an archive to data writers. Stateless dynamic format plugins are
not data-restore prerequisites. Retain unavailable job bindings and their original
artifacts during recovery. Existing legacy built-in jobs remain readable.

## Related documentation

- [Configuration Reference](CONFIGURATION_REFERENCE.md)
- [Container Image](CONTAINER_IMAGE.md)
- [Database Setup](DATABASE_SETUP.md)
- [Security](SECURITY.md)
- [Operations Guide](OPERATIONS_GUIDE.md)
- [Deployment Checklist](DEPLOYMENT_CHECKLIST.md)
- [Accessibility Evidence](ACCESSIBILITY.md)
