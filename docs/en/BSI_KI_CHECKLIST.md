# BSI Criteria Checklist for AI Models

This worksheet relates AI review questions to Taxonomy capabilities. For each check record the installed revision, configuration, sample, result and reviewer. A completed review applies to the deployment examined.

---

## Table of Contents

1. [Model Selection and Provenance](#model-selection-and-provenance)
2. [Integration Control](#integration-control)
3. [Logging and Traceability](#logging-and-traceability)
4. [Data Sovereignty](#data-sovereignty)
5. [Robustness and Resilience](#robustness-and-resilience)
6. [Transparency and Explainability](#transparency-and-explainability)
7. [Human Oversight](#human-oversight)
8. [Prompt Injection Protection](#prompt-injection-protection)
9. [SBOM and Supply Chain](#sbom-and-supply-chain)
10. [Bias Protection](#bias-protection)
11. [Regular Review](#regular-review)
12. [Summary](#summary)

---

## Model Selection and Provenance

Record the application version, enabled provider, endpoint and served model. For a loaded local encoder, **Help → About this application** shows model and tokenizer checksums. A remote model name alone does not identify the exact weights used by a service. [Providers](AI_PROVIDERS.md) · [AI transparency](AI_TRANSPARENCY.md)

## Integration Control

Check permissions for prompt templates, provider selection and the input-size and request limits configured for the installation. Record the effective values and the behavior on exceeding them. [Configuration](CONFIGURATION_REFERENCE.md)

## Logging and Traceability

The selected run may provide the provider, original responses, duration and errors. A project snapshot binds assessments and evidence to a requirement version. Security events and model checkpoints have separate records. Check access, enabled logging and retention in the target installation. [Decision report](DECISION_RATIONALE_REPORT.md) · [Security](SECURITY.md)

## Data Sovereignty

A preloaded ONNX model enables local embedding inference. A self-hosted OpenAI-compatible server can provide generative analysis. Check network routes, processing locations, retention and data classes for every active service. Prompts can contain personal data supplied in input. [AI providers](AI_PROVIDERS.md) · [Data protection](DATA_PROTECTION.md)

## Robustness and Resilience

Exercise normal operation, missing responses and interruption using the intended model. Inspect whether unfinished work remains visible and which saved answers are reused during an eligible continuation. [Job centre](PROJECT_REQUIREMENT_PORTFOLIO.md#portfolio-journal-recovery)

## Transparency and Explainability

Check a positive score, an explicit zero, a skipped question and an open relationship in a representative case. Only some catalogue nodes receive an independent assessment. Model quality and completeness require independent domain criteria. [Scoring rules](TAXONOMY_SCORING.md) · [Reference review](../testing/reference-architecture-playbook.md)

## Human Oversight

A started job can save answers automatically. Check who can adopt a requirement version, confirm a relationship proposal or publish a model checkpoint. [Project portfolio](PROJECT_REQUIREMENT_PORTFOLIO.md) · [Architecture editor](ARCHITECTURE_EDITOR.md)

## Prompt Injection Protection

Size limits, managed templates and structured response validation constrain individual inputs and processing steps. Test the deployed model with irrelevant instructions in a sample document and check which text appears as evidence in the result. [AI transparency](AI_TRANSPARENCY.md)

## SBOM and Supply Chain

Verify the CycloneDX bill of materials for the build being deployed and the provenance of additional models and extensions. The application MIT license and third-party notices identify separate terms. [License](../../LICENSE) · [Third-party notices](../../THIRD-PARTY-NOTICES.md)

## Bias Protection

Compare model responses against criteria fixed before the run, including difficult, ambiguous and multilingual examples. Assess embedding retrieval and generation separately. Record the open cases and the reviewer responsible. [Observed local retrieval performance](../testing/local-onnx-multilingual-retrieval.md)

## Regular Review

These intervals are a suggested operating schedule.

| Interval | Activity | Responsible |
|---|---|---|
| **Monthly** | SBOM review for known vulnerabilities | IT Security Officer |
| **Quarterly** | Provider comparison and bias sampling | AI Subject Matter Expert |
| **Semi-annually** | Review of BSI checklist against current BSI guidelines | IT Security Officer |
| **Annually** | Full AI audit including risk classification | Data Protection Officer + IT Security |

## Summary

Record the evidence, outstanding items, owner and due date for each check. An overall assessment needs results from the installation under review.

## Related Documentation

- [AI Transparency](AI_TRANSPARENCY.md) — AI transparency and data flows
- [AI Providers](AI_PROVIDERS.md) — LLM provider configuration
- [Security](SECURITY.md) — Security architecture
- [Data Protection](DATA_PROTECTION.md) — Data protection and GDPR
- [Deployment Checklist](DEPLOYMENT_CHECKLIST.md) — Deployment checklist for government environments
- [AI Literacy Concept](AI_LITERACY_CONCEPT.md) — Training concept per EU AI Act Art. 4
