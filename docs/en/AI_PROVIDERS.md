# AI Providers

The Taxonomy Architecture Analyzer supports multiple LLM (Large Language Model) providers for AI-powered analysis. This guide explains how providers are selected, configured, and monitored at runtime.

## Table of Contents

- [Overview](#overview)
- [Development and result quality](#development-and-result-quality)
- [Supported Providers](#supported-providers)
- [Custom OpenAI-Compatible Endpoint](#custom-openai-compatible-endpoint)
- [Provider Selection](#provider-selection)
- [Per-Request Provider Override](#per-request-provider-override)
- [AI Status Indicator](#ai-status-indicator)
- [LLM Diagnostics](#llm-diagnostics)
- [Rate Limiting and Throttling](#rate-limiting-and-throttling)
- [Mock Mode](#mock-mode)
- [Prompt Template Editor](#prompt-template-editor)
- [LLM Communication Log](#llm-communication-log)
- [Timeout Configuration](#timeout-configuration)
- [Environment Variables](#environment-variables)
- [Related Documentation](#related-documentation)

---

## Overview

The `LlmService` is the central component for AI analysis. It supports eight built-in providers plus registered provider extensions and implements budget-constrained scoring, streaming analysis, rate limiting, diagnostics, and per-request provider selection.

---

## Development and result quality

Choose a model for the work being tested. A smaller generative model can exercise
analysis, clarification, review, persistence and export workflows even when its
architecture proposals need more human correction. Functional development does
not require the highest available model quality or a particular GPU class.

| Evaluation | Suitable input | What it establishes |
|---|---|---|
| Deterministic software checks | Prepared or recorded model responses and explicit error cases | Behavior of the tested state changes, validation, review controls and exports |
| Live integration checks | A smaller real model with representative bounded requirements | Compatibility of that model/server with the tested workflow, response contract and input size |
| Architecture-quality assessment | The same cases evaluated with selected models and human review | Completeness, contradictions, unsupported assumptions, usefulness and correction effort |

Prepared responses and the [mock mode](#mock-mode) do not measure live-model
quality. The simple mock mode supplies prepared scores; use the existing
[scenario fixtures](../testing/scenario-acceptance.md) for the richer workflows
they cover. A stronger model may improve proposals, but this needs evaluation on
the actual tasks rather than inference from parameter count or hardware alone.

For live development, require enough context for representative inputs, the
expected structured responses and acceptable latency. Match the
[custom endpoint contract and context limits](../dev/custom-llm.md#completion-and-context-limits)
to the served model. Keep malformed or incomplete responses visible as errors;
do not turn them into valid negative findings. Recheck model-dependent behavior
when changing models. `LOCAL_ONNX` supplies embeddings rather than generative
responses and cannot substitute for these live generative checks.

The [evaluation plan](../research/evaluation.md) separates technical evidence from
architectural quality. [Copilot and Autopilot](COPILOT_AUTOPILOT.md) documents the
existing automation and cost-policy requirements; choosing a self-hosted endpoint
does not automatically declare it unmetered.

---

## Supported Providers

| Provider | Default model | Configuration | API key required |
|---|---|---|---|
| **Google Gemini** | gemini-3-flash-preview | `GEMINI_API_KEY` | Yes |
| **OpenAI** | gpt-4o-mini | `OPENAI_API_KEY` | Yes |
| **DeepSeek** | deepseek-chat | `DEEPSEEK_API_KEY` | Yes |
| **Qwen** (Alibaba) | qwen-plus | `DASHSCOPE_API_KEY` | Yes |
| **Llama** | llama3.1-70b | `LLAMA_API_KEY` | Yes |
| **Mistral** | mistral-small-latest | `MISTRAL_API_KEY` | Yes |
| **CUSTOM_OPENAI** | operator-defined | `CUSTOM_LLM_URL`, `CUSTOM_LLM_MODEL`, optionally `CUSTOM_LLM_API_KEY` | No |
| **LOCAL_ONNX** | paraphrase-multilingual-MiniLM-L12-v2 | local embedding settings | No |

`CUSTOM_OPENAI` is a generative LLM integration for OpenAI-compatible Chat Completions servers. `LOCAL_ONNX` is different: it provides local embedding-based similarity scoring and does not generate textual LLM responses.
Embedding inference is disabled by default. To run `LOCAL_ONNX`, set
`LLM_PROVIDER=LOCAL_ONNX` and `TAXONOMY_EMBEDDING_ENABLED=true`, then supply a
readable pre-downloaded model directory or explicitly allow runtime download.
Automatic node/relation vector indexing starts whenever embeddings are enabled,
independently of `LLM_PROVIDER`; catalogue-only workers do not build a global
embedding index. For a generative LLM together with local semantic search, keep
`LLM_PROVIDER=CUSTOM_OPENAI` (or your other generative provider) and enable
embeddings separately. `LOCAL_ONNX` remains the provider for local
embedding-based similarity scoring. This startup path does not replace the need
for a verified recovery plan for other Lucene indexes.

The default embedding profile is `MULTILINGUAL_MINILM_L12`: 384 dimensions, normalized mean pooling, at most 128 tokens and no query or document prefix. Set `TAXONOMY_EMBEDDING_MODEL_PROFILE` to select the matching runtime contract and follow the [pinned provisioning guide](../testing/multilingual-model-provisioning.md). `TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD=false` remains the default. The explicit `BGE_SMALL_EN` profile retains the legacy English model; switching profiles requires rebuilding the semantic index and discarding cached vectors.

---

## Custom OpenAI-Compatible Endpoint

Use `CUSTOM_OPENAI` to connect Taxonomy to a self-hosted or otherwise operator-controlled OpenAI-compatible server:

```bash
export LLM_PROVIDER=CUSTOM_OPENAI
export CUSTOM_LLM_URL=https://llm.example.internal/v1/chat/completions
export CUSTOM_LLM_MODEL=architecture-model
```

Authentication is optional:

```bash
export CUSTOM_LLM_API_KEY=secret-token
```

With an empty API key, Taxonomy sends no `Authorization` header. With a configured key, it sends Bearer authentication. Both URL and model are mandatory. Guided Helm/native checks require HTTPS for non-loopback endpoints and reject embedded credentials, queries and fragments. Configure the server certificate/CA trust and network policy; a model server in another Pod or container is not loopback. HTTP is accepted there only for exact local loopback hosts.

See [Custom OpenAI-Compatible LLM](../dev/custom-llm.md) for the JSON contract, Docker examples, security guidance, and troubleshooting.

---

## Provider Selection

The system uses the following priority to determine which provider handles a request:

1. **Per-request override** — selected by the frontend for an individual request.
2. **Explicit configuration** — `LLM_PROVIDER` or `llm.provider`.
3. **Automatic detection** — the first complete configuration in this order:
   - GEMINI → OPENAI → DEEPSEEK → QWEN → LLAMA → MISTRAL → CUSTOM_OPENAI
4. **Default** — GEMINI when no provider configuration can be detected.

For the standard cloud providers, automatic detection checks the corresponding API key. For `CUSTOM_OPENAI`, it checks for a valid `CUSTOM_LLM_URL` and a non-empty `CUSTOM_LLM_MODEL`; its API key remains optional.

### Checking the Active Provider

```bash
curl http://localhost:8080/api/ai-status
```

Example:

```json
{
  "available": true,
  "provider": "Custom OpenAI-compatible",
  "connectionStatus": "REACHABLE",
  "availableProviders": ["LOCAL_ONNX", "CUSTOM_OPENAI"]
}
```

`availableProviders` lists `LOCAL_ONNX` as a selectable provider even if
embedding inference is not yet enabled or its model is unavailable. Selection
alone is not a readiness signal; check `GET /api/embedding/status` and perform
a real local scoring/search acceptance. Cloud providers are added when their
API key is configured; `CUSTOM_OPENAI` is added when URL and model are complete
and valid.

---

## Per-Request Provider Override

The frontend can select a provider for an individual analysis request:

1. `llmService.setRequestProvider(provider)` stores the override before analysis.
2. `getActiveProvider()` evaluates the request override first.
3. `llmService.clearRequestProvider()` removes it in a `finally` block.

This allows users to compare providers without changing the global deployment configuration.

---

## AI Status Indicator

The navigation bar shows the current AI state:

| Badge | State | Meaning |
|---|---|---|
| 🟢 **AI: [Provider Name]** | Full | A generative HTTP provider or mock mode is available. |
| 🟡 **AI: [Provider Name]** | Limited | Local embedding-based analysis is available. |
| 🔴 **AI: Unavailable** | Unavailable | The selected provider lacks mandatory configuration and no usable local fallback is loaded. |
| ⚠️ **AI: Unknown** | Error | The status request failed or the application is still starting. |

For the active `CUSTOM_OPENAI` provider, Taxonomy makes a bounded `GET` request to the configured server's `/models` endpoint and caches the result briefly. A green **Server reachable** badge means the server responded; it does not prove that the selected model can generate an answer. Connection errors and rejected credentials are red. If the optional models endpoint is unsupported, the badge is yellow and an analysis can still be attempted. The check never generates a completion. Verify both `CUSTOM_LLM_URL` and `CUSTOM_LLM_MODEL`; a missing `CUSTOM_LLM_API_KEY` is valid for an unauthenticated trusted server.

---

## LLM Diagnostics

The admin diagnostics panel shows:

- active provider;
- whether its connection configuration is present;
- a masked API-key prefix when a real key is configured;
- total, successful, and failed calls;
- the time and result of the last call;
- the last error.

```bash
curl -u admin:password http://localhost:8080/api/diagnostics
```

Use **Test Connection** in the diagnostics panel to send a real test request.

---

## Rate Limiting and Throttling

### Outgoing LLM throttle

Each HTTP gateway has an independent sliding-window throttle. Provider-specific preferences use:

```text
llm.rpm.<provider-id-in-lowercase>
```

For the custom provider this is:

```text
llm.rpm.custom_openai
```

The custom endpoint defaults to `0`, meaning no outgoing RPM throttle. The Gemini gateway retains its free-tier-oriented default.

### Incoming rate limit

`TAXONOMY_RATE_LIMIT_PER_MINUTE` limits admitted LLM-backed requests per stable authenticated identity. Verified local and STABLE Keycloak logins share one budget per stable principal ID. In LEGACY mode, Keycloak browser and bearer logins share the immutable issuer/subject (`iss`/`sub`). Rejected requests, forwarding headers and peer addresses do not define or consume a budget. HTTP `429` includes `Retry-After` and `Cache-Control: no-store`. The in-memory counters are per application instance, not cluster-global.

---

## Mock Mode

Enable mock mode to bypass real LLM calls:

```bash
LLM_MOCK=true
```

Mock mode returns deterministic prepared scores, needs no API key, and is intended for tests, screenshots, and offline development.

---

## Prompt Template Editor

Administrators can change the domain instructions without redeploying under **Admin mode → Prompt Templates**. This includes reuse review, relation search, architecture dialogue, architecture focus suggestions, reformulation, reconciliation, and classification of mail subjects.

Taxonomy stores overrides in the shared database. They survive restarts and apply across instances of the same installation. Use **Reset to Default** to restore the shipped template. New reformulations capture the effective synthesis and reconciliation templates when they start. Resuming a saved reformulation uses its archived templates.

Saved relation analyses also retain the identity of their instructions. If those instructions have changed, continuation reports a conflict; start a new analysis to apply the changed templates. Already prepared distributed relation tasks finish with their captured instructions. Runs using the shipped defaults remain compatible with earlier saved analyses.

A database backup includes the saved overrides. The application’s settings export omits them. Include the application database when transferring customised prompts to another installation.

The application supplies the technical response contract and validates candidate identities and evidence. For reuse review, the provider evaluates small groups of candidates of the same kind and selects from the supplied evidence spans. Taxonomy copies the selected spans directly from the source texts.

---

## LLM Communication Log

The admin communication log records the prompt and raw generated text for analysis calls. Use it to inspect response-format violations, unexpected scores, and prompt effectiveness. Secrets and authorization headers are not written into the prompt body.

---

## Timeout Configuration

The runtime preference `llm.timeout.seconds` controls the HTTP read timeout. `llm.retry.max` controls retries for retryable server errors and timeouts.

```bash
curl -u admin:password -X PUT \
  -H "Content-Type: application/json" \
  -d '{"llm.timeout.seconds": 90, "llm.retry.max": 2}' \
  http://localhost:8080/api/preferences
```

Self-hosted models may require a longer timeout during first-model load.

---

## Environment Variables

| Variable | Description |
|---|---|
| `LLM_PROVIDER` | Explicit provider selection, including `CUSTOM_OPENAI` and `LOCAL_ONNX` |
| `LLM_MOCK` | Enable deterministic mock mode |
| `GEMINI_API_KEY` | Google Gemini API key |
| `OPENAI_API_KEY` | OpenAI API key |
| `DEEPSEEK_API_KEY` | DeepSeek API key |
| `DASHSCOPE_API_KEY` | Alibaba DashScope API key for Qwen |
| `LLAMA_API_KEY` | Llama API key |
| `MISTRAL_API_KEY` | Mistral API key |
| `CUSTOM_LLM_URL` | Complete custom OpenAI-compatible Chat Completions endpoint |
| `CUSTOM_LLM_MODEL` | Model identifier sent to the custom endpoint |
| `CUSTOM_LLM_API_KEY` | Optional Bearer token for the custom endpoint |
| `TAXONOMY_RATE_LIMIT_PER_MINUTE` | Admitted LLM requests per stable authenticated identity and minute |

See the [Configuration Reference](CONFIGURATION_REFERENCE.md) for the canonical property mapping.

---

## Related Documentation

- [Custom OpenAI-Compatible LLM](../dev/custom-llm.md)
- [Configuration Reference](CONFIGURATION_REFERENCE.md)
- [Preferences](PREFERENCES.md)
- [Security](SECURITY.md)
- [API Reference](API_REFERENCE.md)
