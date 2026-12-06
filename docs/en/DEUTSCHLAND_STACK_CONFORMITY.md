# Deutschland-Stack Architecture Principles — Conformity Assessment

This project assessment maps Taxonomy features to eight [Deutschland-Stack architecture principles](https://deutschland-stack.gov.de/gesamtbild/#architekturprinzipien). An adopting organization can use the evidence and acceptance steps below to assess a particular deployment.

## 1. Offene Standards (Open Standards)

The REST interface is documented in OpenAPI. ArchiMate exchange uses explicit profiles and reports representation losses. The workbench exports a bounded ArchiMate 3.1 subset. [API reference](API_REFERENCE.md) · [Export profiles and evidence](FEATURE_MATRIX.md)

## 2. Open Source First

The application code is MIT licensed. Model weights, catalogues and other third-party material have their own provenance and licensing terms. [License](../../LICENSE) · [Third-party notices](../../THIRD-PARTY-NOTICES.md)

## 3. Interoperabilität und Anschlussfähigkeit (Interoperability)

In addition to REST, import profiles include UAF, APQC and C4. For each recipient check the supported format, direction, profile and losses. [Framework import](FRAMEWORK_IMPORT.md) · [Sparx exchange](../features/sparx-integration.md)

## 4. Modularität und Wiederverwendbarkeit (Modularity & Reuse)

A single executable Spring Boot application composes the feature modules and versioned extension interfaces. The module inventory documents their responsibilities and dependencies. [Module boundaries](MODULE_BOUNDARIES.md)

## 5. Integration bestehender Lösungen (Integration of Existing Solutions)

Keycloak can provide sign-in. Existing models can be exchanged through the documented profiles. Versioned administrative references can provide context for a requirement. [Keycloak setup](KEYCLOAK_SETUP.md) · [Administrative references](VERWALTUNGSINTEGRATION.md)

## 6. Skalierbarkeit und Zukunftsfähigkeit (Scalability & Future-Readiness)

The application supports container deployment. An external Artemis broker can distribute analysis work to workers. Multiple web replicas and high availability require separate deployment evidence. [Operations guide](OPERATIONS_GUIDE.md)

## 7. Sichere, effiziente, vertrauenswürdige Systeme (Secure, Efficient, Trustworthy Systems)

The application distinguishes READER, USER, ARCHITECT and ADMIN. Workspace access and OAuth scopes also matter for individual operations. Deployment sign-off covers the chosen identity, persistence and provider configuration. [Security](SECURITY.md) · [Deployment checklist](DEPLOYMENT_CHECKLIST.md)

## 8. Kooperationsorientiertes Ökosystem (Cooperative Ecosystem)

The public repository contains source, build instructions and verification scenarios. Published release artifacts can be traced to a specific version. [Repository](../../README.md) · [Container image](CONTAINER_IMAGE.md)
