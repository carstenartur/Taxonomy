# Digital Sovereignty

## Sovereignty Criteria

Operators choose where to host requirements, search indexes, Git history and model servers. The application can run on premises. When a hosted generative provider is selected, the application sends the content assembled for that operation to the configured endpoint. [AI transparency](AI_TRANSPARENCY.md) · [Data protection](DATA_PROTECTION.md)

## openCode Compatibility

The application source is publicly available under the MIT License. Build instructions, third-party notices and versioned release artifacts provide material for assessing publication or reuse. Admission to openCode is a decision for the platform. [License](../../LICENSE) · [Third-party notices](../../THIRD-PARTY-NOTICES.md)

## German Federal Cloud (DVC) Compatibility

Operators assessing German Federal Cloud deployment can use the container image, Helm chart, readiness probe and operations guidance. The application checks repository and workspace access. Tenant isolation, availability and recovery require evidence for the specific installation. An external Artemis broker can distribute analysis to workers. [Deployment](DEPLOYMENT_GUIDE.md) · [Repository topology](REPOSITORY_TOPOLOGY.md) · [Operations](OPERATIONS_GUIDE.md)

## Reusability by Government Agencies

The interface and user guides are available in English and German. Agencies can configure the database, local or Keycloak sign-in, model endpoints and working copies. Model delivery uses format-specific exchange profiles. [Configuration](CONFIGURATION_REFERENCE.md) · [Export boundaries](FEATURE_MATRIX.md) · [Administrative references](VERWALTUNGSINTEGRATION.md)

## Configuration for Sovereign Operation

For an isolated installation, provision the image, dependencies and required model artifacts in advance. Local semantic search and similarity scoring can use preloaded ONNX embeddings with downloads disabled. Generative relation assessment and reformulation require a reachable model server, such as a self-hosted OpenAI-compatible service configured through `CUSTOM_OPENAI`. Operators control network access, backup and recovery. For hosted providers, verify the processing location for the actual endpoint and service agreement. [Model provisioning](../testing/multilingual-model-provisioning.md) · [AI providers](AI_PROVIDERS.md) · [Deployment checklist](DEPLOYMENT_CHECKLIST.md)

## Deutschland-Stack Architecture Principles

The project assessment maps each principle to implemented features and their evidence. [Deutschland-Stack principles](DEUTSCHLAND_STACK_CONFORMITY.md)

## Related Documentation

[Security](SECURITY.md) · [Data protection](DATA_PROTECTION.md) · [Accessibility](ACCESSIBILITY.md) · [Knowledge preservation](USE_CASE_WISSENSKONSERVIERUNG.md)
