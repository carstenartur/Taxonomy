# Deployment Checklist — Government / Enterprise Environments

This checklist is a release gate for controlled Taxonomy deployments. A checked item must be backed by an observed result, configuration record, or test protocol — not only by the presence of documentation.

## 1. Architecture and persistence decision

- [ ] **Deployment topology approved** — VM, Kubernetes, Docker host, or managed platform documented.
- [ ] **Database selected**:
  - PostgreSQL with released Flyway migrations and `TAXONOMY_DDL_AUTO=validate` for multi-user production, or
  - file-backed HSQLDB only for small controlled installations.
- [ ] **No in-memory production database** — `jdbc:hsqldb:mem:` is not used for persistent deployments.
- [ ] **Schema management defined** — released PostgreSQL/JGit Core Flyway migrations and restore procedure verified; SQL Server and Oracle remain evaluation profiles pending migration/upgrade/recovery qualification.
- [ ] **Persistent Lucene index configured** — `TAXONOMY_SEARCH_DIRECTORY_TYPE=local-filesystem` and a persistent root path.
- [ ] **Persistent storage mounted** — `/app/data` or the database volume survives container recreation.
- [ ] **Restart persistence test passed** — create a user/workspace/change, restart or recreate the container, and verify the state remains available.
- [ ] **Backup and restore test completed** — database (including JGit packs/refs), a matching index snapshot where applicable, uploaded provenance data and configuration secrets are covered; Compose backup resolves the actual service volume.

### Supported embedded production baseline

The supplied `docker-compose.prod.yml` configures:

```text
SPRING_PROFILES_ACTIVE=production,hsqldb
TAXONOMY_DATASOURCE_URL=jdbc:hsqldb:file:/app/data/taxonomydb;hsqldb.default_table_type=cached;hsqldb.write_delay_millis=0;shutdown=true
TAXONOMY_DDL_AUTO=update
TAXONOMY_SEARCH_DIRECTORY_TYPE=local-filesystem
TAXONOMY_SEARCH_DIRECTORY_ROOT=/app/data/lucene-index
```

For larger or business-critical deployments, use `production,postgres` with
`TAXONOMY_DDL_AUTO=validate`. A cross-database transfer requires a separate,
verified data migration; changing a profile does not copy existing records.

## 2. Security configuration

- [ ] **Login-mode credentials supplied** — local production login requires a strong `TAXONOMY_ADMIN_PASSWORD`; production Compose refuses a missing value. Guided Helm `authentication.mode=keycloak` instead requires the configured OIDC issuer/client and `KEYCLOAK_CLIENT_SECRET`, with no local bootstrap password. Any optional machine token remains independently validated.
- [ ] **Default `admin/admin` rejected** — verify the deployment does not start or go live with the default password.
- [ ] **Password change policy enabled** — `TAXONOMY_REQUIRE_PASSWORD_CHANGE=true`.
- [ ] **Brute-force protection enabled** — `TAXONOMY_LOGIN_RATE_LIMIT=true`.
- [ ] **Security audit logging enabled** — `TAXONOMY_AUDIT_LOGGING=true`.
- [ ] **Swagger restricted or disabled** — `TAXONOMY_SWAGGER_PUBLIC=false` and preferably `TAXONOMY_SPRINGDOC_ENABLED=false`.
- [ ] **TLS termination configured** — use Caddy, nginx, ingress, or native TLS; port 8080 remains internal.
- [ ] **Role assignment reviewed** — test READER, USER, ARCHITECT and ADMIN separately with their intended permissions. The local bootstrap administrator has multiple roles, so use a separate ADMIN-only account for that check.
- [ ] **Admin functions verified** — diagnostics, prompt templates, logs and preferences require `ROLE_ADMIN`; no second shared admin password is used.
- [ ] **CSRF verified for browser sessions** — unsafe requests with a form-login session fail without a CSRF token.
- [ ] **Stateless API authentication verified** — Basic/Bearer clients are explicitly authenticated and do not reuse browser session cookies.
- [ ] **Mutating endpoint matrix reviewed** — import, document/provenance, relation, DSL, Git, context and workspace writes require the intended role.

## 3. Network and AI configuration

- [ ] **Provider selected and documented** — provider, model, region, data processing and retention are recorded.
- [ ] **Secrets stored outside source control** — platform secret store or Docker/Kubernetes secrets used.
- [ ] **LLM quotas configured** — `TAXONOMY_LLM_RPM` and timeout values match the provider contract.
- [ ] **Cloud provider outbound destinations restricted** where network policy supports allowlisting.
- [ ] **Local model policy decided** — runtime downloads are disabled for controlled production with `TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD=false`.
- [ ] **Model revision and checksum recorded** when a local embedding model is deployed.
- [ ] **Network-isolated claim verified** — all browser assets and model files must be locally available; `LOCAL_ONNX` alone only makes the AI execution local.

## 4. Data protection and AI governance

- [ ] Data protection impact assessment completed where required.
- [ ] Data retention/deletion policy covers requirements, documents, prompts, model responses, logs, users and workspaces.
- [ ] Data processing agreement exists for every cloud LLM provider.
- [ ] Prompt and response logging policy reviewed for confidential information.
- [ ] AI transparency documentation adapted to the actual provider and deployment.
- [ ] Human review responsibilities for proposed relations and architecture recommendations are assigned.
- [ ] AI literacy training completed for relevant users.

## 5. Supply chain and release integrity

- [ ] Release version and Git commit recorded.
- [ ] Zenodo DOI recorded when the deployment is tied to an archived research release.
- [ ] CycloneDX SBOM reviewed.
- [ ] Vulnerability scanner executed against dependencies and container image.
- [ ] The SBOM companion document is not treated as a vulnerability or exploitability assessment.
- [ ] Base image, Java runtime, Maven dependencies, browser libraries and AI model revisions are pinned.
- [ ] Image digest used for reproducible production deployments instead of a mutable `latest` tag.
- [ ] Third-party licenses and notices reviewed.

## 6. Accessibility and software ergonomics

- [ ] Authenticated axe workflow passes for the release commit.
- [ ] Full primary workflow completed using keyboard only.
- [ ] NVDA/JAWS and VoiceOver tests completed for the primary workflow.
- [ ] 200 % and 400 % zoom tests passed.
- [ ] 320 CSS-pixel and touch-device tests passed.
- [ ] Architecture and graph views have equivalent table/structured-text alternatives.
- [ ] A deployment-specific accessibility statement and feedback channel are published.
- [ ] Expert-only functions are separated or clearly labelled; diagnostics are not shown in the default work area.

## 7. Monitoring and operations

- [ ] Load balancer/container health check uses `/actuator/health/readiness`.
- [ ] Liveness check uses `/actuator/health/liveness`.
- [ ] Prometheus endpoint access is restricted to monitoring infrastructure.
- [ ] Log retention, redaction and rotation are configured.
- [ ] Alerts exist for readiness failures, authentication anomalies, high error rate, memory pressure and failed background initialization.
- [ ] Recovery procedure for failed taxonomy initialization documented.
- [ ] Workspace and repository consistency checks scheduled.

## 8. Post-deployment acceptance

- [ ] Login and forced password change behave as configured.
- [ ] The selected catalogue loads and its revision and root entries match the agreed reference.
- [ ] Requirement analysis succeeds with the selected provider.
- [ ] Interactive and non-interactive analyses produce consistent, traceable results.
- [ ] Hypotheses are stored in the active workspace and their committed TaxDSL parses successfully.
- [ ] Relation acceptance/rejection respects workspace isolation.
- [ ] Branch, compare, merge, cherry-pick and restore workflows pass with real data.
- [ ] Imports use the configured working branch rather than an undocumented hard-coded branch.
- [ ] ArchiMate, Visio, Mermaid, JSON and report exports open in their target tools.
- [ ] Restart persistence test is repeated against the deployed environment.
- [ ] Backup restoration is verified on a separate instance.

## Pilot acceptance for each organization and use case

Record the organization, business process, permitted data classification, deployment, image digest, catalogue revision, model and required target products. Before testing, agree on mandatory business outcomes, expected concurrent users, maximum wait, recovery point objective (RPO) and recovery time objective (RTO). Start with synthetic data in a dedicated test deployment.

| Check | Action and expected result | Decision evidence |
|---|---|---|
| Private projects and roles | Give two accounts access to their own private repositories. In each, create a project with the same requirement title and different marker text. Each account sees its own marker in its list, analysis and export. A saved link to the other account's private result denies access. A READER can read an authorized view. An attempted edit as READER fails and preserves the revision. | Record roles, repository assignments, markers, revisions, responses and an export extract. Identify public or intentionally shared content before testing. [Access model](SECURITY.md) |
| Model and data flow | Submit a synthetic marker through the intended analysis path. Match the selected provider and model to run diagnostics. Check browser and server connections, diagnostics, exports, retention and the deletion procedure for this case. For an isolated deployment, deny external egress from both browser and application. Exercise local embeddings and any required generative model with their respective tasks. | Record model revision, observed destinations, permitted data classes and storage locations. Remove secrets and input text from shared logs. [AI providers](AI_PROVIDERS.md) · [Data protection](DATA_PROTECTION.md) |
| Load, interruption and recovery | Run the agreed number of concurrent analyses in the selected operating mode. Measure wait times and confirm terminal states. Cancel a queued job and check the cancellation. In an isolated recovery exercise, restore a known project, source and DSL commit into a fresh target. Compare login, roles, search results and an export with the original state. | Record the last recovered change and time of successful functional verification, observed data loss and recovery time, and compare with the agreed limits. Use the database-specific native procedure for full installation recovery. [HSQLDB](../testing/native-installation-recovery.md) · [PostgreSQL 16](../testing/native-postgresql-recovery.md) · [Multi-user operation](MULTIUSER_ANALYSIS.md) |
| Business process and target products | A domain reviewer defines mandatory roles, directed relationships and at least one case that must remain unaccepted. The reviewer checks source evidence, unresolved proposals and the saved decision after reopening. Open each required export in the deployed product version. Compare roles, direction and labels. If the process requires a return import, compare identities and changes. | Record expected and observed outcomes, reasons for deviations, the file, product version and inspection result. [Scenario acceptance](../testing/scenario-acceptance.md) · [Product evidence](../qa/standards-interoperability.md) |
| Accessibility | A participant completes the intended task through result verification using the keyboard and the deployed screen reader/browser combination. Read the same roles and relationship directions from the text or table view as from the diagram. Where accessible PDF is required, inspect the exported file for structure tags, reading order and a meaningful text equivalent of the diagram. | Record the task, assistive technology and versions, expected and observed outcome, and remaining obstacles. [Evidence matrix](ACCESSIBILITY.md) |

For each check record **passed**, **failed**, **open** or **outside the agreed scope**, with a reason and evidence. Stop the affected use if another account's private data appears, data reaches an unapproved model destination, or measured data loss exceeds the agreed limit. Repeat the same case after correction. Keep approval for that scope pending while a mandatory check is open or failed.

## Sign-off

| Checkpoint | Responsible | Evidence / ticket | Date | Approval |
|---|---|---|---|---|
| Architecture and persistence | | | | |
| Business acceptance for the named process | | | | |
| Security | | | | |
| Data protection / AI governance | | | | |
| Accessibility | | | | |
| Operations and recovery | | | | |
| Pilot or production decision for the recorded scope | | | | |

## Related documentation

- [Deployment Guide](DEPLOYMENT_GUIDE.md)
- [Configuration Reference](CONFIGURATION_REFERENCE.md)
- [Database Setup](DATABASE_SETUP.md)
- [Security](SECURITY.md)
- [Operations Guide](OPERATIONS_GUIDE.md)
- [Accessibility Evidence](ACCESSIBILITY.md)
- [AI Transparency](AI_TRANSPARENCY.md)
- [Data Protection](DATA_PROTECTION.md)
