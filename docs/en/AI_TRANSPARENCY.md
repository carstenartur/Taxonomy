# AI Transparency

This document describes the AI components, data flows and available evidence for architecture work in government and enterprise settings.

---

## Table of Contents

1. [AI System Classification](#ai-system-classification)
2. [AI Components Overview](#ai-components-overview)
3. [Supported LLM Providers](#supported-llm-providers)
4. [Data Flows](#data-flows)
5. [Scoring and Explainability](#scoring-and-explainability)
6. [Local Embedding Model](#local-embedding-model)
7. [Human Oversight](#human-oversight)
8. [Limitations and Risks](#limitations-and-risks)
9. [Diagnostics and Monitoring](#diagnostics-and-monitoring)
10. [Configuration for Government Use](#configuration-for-government-use)
11. [Evidence for assessing AI use](#eu-ai-act-compliance-timeline)
12. [Evidence for a BSI-oriented review](#bsi-compliance)

---

## AI System Classification

The intended product purpose and data flows provide a starting point for assessing an actual deployment.

| Aspect | Assessment |
|---|---|
| **Deployment context** | Decision support for architecture and requirement analysis. Assess the purpose, data, model operation and effects of the proposed deployment. |
| **Purpose** | Decision-support tool for IT architects. All AI outputs are advisory and require human review. |
| **Automation** | Once started, Taxonomy can issue model requests, save valid answers and derive proposals. Adopting a proposal into a requirement or working architecture requires the corresponding review decision. |
| **Data in scope** | Requirement text, document excerpts, saved model evidence and account records can contain personal data. Processing of submitted text depends on the selected provider. |

---

## AI Components Overview

Taxonomy uses generative models and local embeddings for different parts of the workflow.

### 1. LLM-Based Analysis (Cloud or Local)

| Aspect | Detail |
|---|---|
| **Purpose** | Score taxonomy nodes (0–100) against a business requirement |
| **Input** | Business requirement text + taxonomy node descriptions |
| **Output** | Relevance scores, justification text, architecture recommendations |
| **Models** | See [Supported LLM Providers](#supported-llm-providers) |
| **Human review** | Required — scores are presented for review, not auto-applied |

### 2. Local Embedding Model (On-Premises)

| Aspect | Detail |
|---|---|
| **Purpose** | Semantic search across taxonomy and architecture elements |
| **Input** | Search queries and taxonomy node descriptions |
| **Output** | Vector embeddings for similarity ranking |
| **Model** | sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2 (384 dimensions, ONNX Runtime) |
| **Data location** | Entirely local — no external API calls |

### 3. AI in Document Import

The document import feature offers two AI-powered modes in addition to the
rule-based extraction:

| Mode | Prompt Code | Purpose | Data Sent to LLM |
|------|-------------|---------|-------------------|
| **AI-Assisted Extraction** | `extract-default` / `extract-regulation` | Extract actionable requirements from document text | Document text (truncated to 15,000 chars) |
| **Direct Architecture Mapping** | `reg-map-default` | Map regulation text to taxonomy nodes | Document text + full taxonomy node list |

**Data sensitivity notes:**

- Document text is sent to the configured LLM provider (cloud or local)
- The full taxonomy node list (code + name, ~2,500 nodes) is included in
  regulation mapping prompts
- No personal data should be included in uploaded documents
- All AI outputs are presented for human review before being applied
- Prompts are customizable via the Admin panel (see [Document Import](DOCUMENT_IMPORT.md))

---

## Supported LLM Providers

The built-in integrations cover Gemini, OpenAI, DeepSeek, Qwen, Llama and Mistral, plus two further execution modes. With `CUSTOM_OPENAI`, Taxonomy sends generative requests to a configured OpenAI-compatible Chat Completions endpoint such as a self-hosted vLLM server. `LOCAL_ONNX` computes embeddings in the application process for search and similarity scoring. Generative relationship assessment and reformulation require a generative provider. Installed extensions can register additional providers.

### Provider Selection

An allowed per-run selection takes precedence over `LLM_PROVIDER`. Without an explicit selection, Taxonomy checks configured cloud keys in the order Gemini, OpenAI, DeepSeek, Qwen, Llama and Mistral, followed by the URL and model for `CUSTOM_OPENAI`. With no configuration, Gemini is selected by default. Running a request requires a usable provider. The [provider reference](AI_PROVIDERS.md) describes bundled model defaults, custom endpoints and readiness checks.


---

## Data Flows

### Cloud LLM Analysis (Gemini, OpenAI, etc.)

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

**Data sent to LLM provider:**

- Business requirement text (user-provided)
- Taxonomy node names and descriptions (from the C3 catalogue)
- Prompt template (system instructions)

**Data NOT sent:**

- User credentials or account information
- IP addresses or session data
- Previous analysis results (unless explicitly included in the prompt)

### Local Analysis (LOCAL_ONNX)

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

**No external data transfer.** All processing happens within the application JVM.

---

## Scoring and Explainability

### How Scores Are Generated

Hierarchical analysis assesses each selected root independently. A positive root score provides a budget for child categories. A supported exclusion closes the branch. A root can remain open with a clarification question if an essential fact is missing. Concrete catalogue products receive independent suitability scores. The local preview and bounded candidate review have separate result types. [Scoring rules and limitations](TAXONOMY_SCORING.md)

### Explanation Traces

Saved assessments can include reasons and evidence from the requirement. Full analysis assesses potential directed relationships separately. The resulting graph can be empty even when all planned search tasks finish. The [decision report](DECISION_RATIONALE_REPORT.md) records the evidence, scope and open questions.

### Limitations of Explainability

- LLM justifications are generated by the model and may not perfectly reflect the internal scoring logic
- Different providers may score the same requirement differently
- Scores should be interpreted as **advisory suggestions**, not definitive assessments
- A `LOCAL_ONNX` score reflects embedding similarity. The encoder does not generate explanatory text.

---

## Local Embedding Model

| Aspect | Detail |
|---|---|
| **Model** | sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2 |
| **Architecture / profile** | Multilingual MiniLM Transformer / `MULTILINGUAL_MINILM_L12` |
| **Dimensions** | 384 |
| **Runtime** | ONNX Runtime via DJL (Deep Java Library) |
| **Download** | Disabled by default; verified pre-provisioning is recommended. Runtime downloads require both enabled embeddings and explicit permission. |
| **Size** | Pinned quantized ONNX weights: 118,453,870 bytes (~113 MiB); tokenizer and configuration files are additional. |
| **Revision / export** | `e8f8c211226b894fcb81acc59f3b34ba3efd5f42` / `onnx/model_quint8_avx2.onnx` |
| **License** | Apache-2.0 |
| **Pre-download** | Use the [pinned provisioning guide](../testing/multilingual-model-provisioning.md), then mount the bundle via `TAXONOMY_EMBEDDING_MODEL_DIR`. |

### What the Embedding Model Does

- Converts text (taxonomy descriptions, search queries) into 384-dimensional vectors
- Enables semantic similarity search (find relevant nodes by meaning, not just keywords)
- Uses mean pooling and unit normalization, with a 128-token input limit and no query or document prefix

The default model is described in its [official model card](https://huggingface.co/sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2). Local inference remains opt-in: `TAXONOMY_EMBEDDING_ENABLED=false` and `TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD=false` are the defaults; choosing `LOCAL_ONNX` alone does not load it.

An explicit `BGE_SMALL_EN` profile remains available for the legacy English model, using CLS pooling, a 512-token limit and the English query prefix. Provision with `MODEL_PROFILE=BGE_SMALL_EN` and select it at runtime with `TAXONOMY_EMBEDDING_MODEL_PROFILE=BGE_SMALL_EN`. Switching profiles requires rebuilding the semantic index and discarding cached vectors.

The [native corpus measurements](../testing/local-onnx-multilingual-retrieval.md) with real inference over the 2,572-entry catalogue placed all six unchanged German/English gold references at rank 1. `LocalOnnxPipelineIT` separately verifies the packaged application's REST acceptance. This is limited evidence, not exhaustive German retrieval acceptance: a predeclared German payroll paraphrase ranked its reference at 25, and an ambiguous German case retrieved neither reference.

### What the Embedding Model Does NOT Do

- Does not send data to external servers
- Does not generate text or make decisions
- Does not automatically remove personal data from input: search queries and indexed text must follow the deployment's data policy

---

## Human Oversight

The application is designed as a **human-in-the-loop** system:

| Stage | Human Role |
|---|---|
| **Input** | Architect writes the business requirement — controls what is analyzed |
| **Analysis review** | Architect reviews scored taxonomy tree — can accept or reject scores |
| **Relation proposals** | AI proposes architecture relations — architect must explicitly accept |
| **Export** | Architect triggers export — reviews output before distribution |
| **Version control** | Architect commits DSL changes — full version history with attribution |

A started job can keep running and save results after the browser closes. Reformulation, adoption and publication have separate review steps.

---

## Limitations and Risks

| Risk | Mitigation |
|---|---|
| **Hallucination** | Scores are always shown alongside the full taxonomy context; architects can verify against the catalogue |
| **Bias** | Multiple providers available for cross-validation; local model available as baseline |
| **Data leakage** | Air-gapped operation possible with `LOCAL_ONNX`; no personal data required in prompts |
| **Availability** | Application functions without AI (browsing, search, export); only analysis requires LLM |
| **Inconsistency** | Same input may produce different scores across providers or across runs; this is inherent to LLM technology |
| **Prompt injection** | Input text is size-limited (`TAXONOMY_LIMITS_MAX_BUSINESS_TEXT`); prompt templates are admin-controlled |

---

## Diagnostics and Monitoring

### AI Status Indicator

**System status** shows the capabilities reported for the selected provider. Local embeddings can enable similarity scoring and search. For `CUSTOM_OPENAI`, Taxonomy also probes the server's optional model-list endpoint. A reachable model list establishes connectivity. A real request is needed to check the selected model's behavior. [Status indicators](AI_PROVIDERS.md)

### Admin Diagnostics Endpoint

`GET /api/diagnostics` requires the `admin:diagnostics` permission. Its response includes the selected provider, configuration state and call statistics. [Provider diagnostics](AI_PROVIDERS.md)

### LLM Communication Log

The analysis interface can display available call details for the run, including prompt, recorded response, provider, duration and errors. These can contain requirement text or excerpts. Inspect the contents of the selected evidence before sharing it.


---

## Configuration for Government Use

### Recommended Configuration

For government deployments requiring maximum data sovereignty:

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

### Processing outside the application server

For generative analysis on your own network, configure a self-hosted [OpenAI-compatible endpoint](AI_PROVIDERS.md). For a hosted service, processing location, retention and permitted data depend on the contracted endpoint and terms. The provider name alone does not establish residency.


---

<a id="eu-ai-act-compliance-timeline"></a>
## Evidence for assessing AI use

The project can use the documented model integration, data flows, roles and human adoption steps when reviewing its deployment. Record the endpoint in use, the data in scope and the agreement with the model operator. Legal classification depends on the particular purpose of use. [EU AI Act](https://eur-lex.europa.eu/eli/reg/2024/1689/oj/eng)

The [AI literacy concept](AI_LITERACY_CONCEPT.md) provides training material for architects, project managers and administrators. Each organization records its own participation and competence checks.

<a id="bsi-compliance"></a>
## Evidence for a BSI-oriented review

The [AI checklist](BSI_KI_CHECKLIST.md) identifies product capabilities and proposed operational checks. Assess the installed version together with deployment-specific evidence.

## Related Documentation

- [AI Providers](AI_PROVIDERS.md) — detailed provider configuration and API keys
- [AI Literacy Concept](AI_LITERACY_CONCEPT.md) — training concept per EU AI Act Art. 4
- [BSI KI Checklist](BSI_KI_CHECKLIST.md) — BSI criteria checklist for AI models
- [Data Protection](DATA_PROTECTION.md) — personal data processing and GDPR compliance
- [Security](SECURITY.md) — authentication, authorization, and security architecture
- [Configuration Reference](CONFIGURATION_REFERENCE.md) — all environment variables
- [Digital Sovereignty](DIGITAL_SOVEREIGNTY.md) — digital sovereignty and openCode compatibility
