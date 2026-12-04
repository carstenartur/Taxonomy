package com.taxonomy.analysis.service;

import com.taxonomy.dto.AiAvailabilityLevel;
import com.taxonomy.extension.api.llm.ProviderId;
import com.taxonomy.extension.api.llm.LlmTransportExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Locale;
import com.taxonomy.catalog.service.LocalEmbeddingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/** Centralises LLM provider selection, credentials, endpoints and readiness diagnostics. */
@Component
public class LlmProviderConfig {

    private static final Logger log = LoggerFactory.getLogger(LlmProviderConfig.class);

    static final String GEMINI_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3-flash-preview:generateContent?key=";

    static final String OPENAI_URL = "https://api.openai.com/v1/chat/completions";
    static final String DEEPSEEK_URL = "https://api.deepseek.com/v1/chat/completions";
    static final String QWEN_URL = "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions";
    static final String LLAMA_URL = "https://api.llama-api.com/chat/completions";
    static final String MISTRAL_URL = "https://api.mistral.ai/v1/chat/completions";

    /** Internal marker for an intentionally unauthenticated custom endpoint. Never sent as a header. */
    static final String CUSTOM_NO_AUTH_API_KEY = "__taxonomy_custom_no_auth__";

    static final String OPENAI_MODEL = "gpt-4o-mini";
    static final String DEEPSEEK_MODEL = "deepseek-chat";
    static final String QWEN_MODEL = "qwen-plus";
    static final String LLAMA_MODEL = "llama3.1-70b";
    static final String MISTRAL_MODEL = "mistral-small-latest";

    private static final ThreadLocal<ProviderId> requestProviderOverride = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> requestMockOverride = new ThreadLocal<>();
    private static final ThreadLocal<RequestProviderScope> providerScopes = new ThreadLocal<>();

    @Value("${llm.provider:}")
    private String llmProviderConfig;

    @Value("${llm.mock:false}")
    private boolean llmMock;

    @Value("${gemini.api.key:}")
    private String geminiApiKey;

    @Value("${openai.api.key:}")
    private String openaiApiKey;

    @Value("${deepseek.api.key:}")
    private String deepseekApiKey;

    @Value("${qwen.api.key:}")
    private String qwenApiKey;

    @Value("${llama.api.key:}")
    private String llamaApiKey;

    @Value("${mistral.api.key:}")
    private String mistralApiKey;

    @Value("${custom.llm.url:}")
    private String customLlmUrl;

    @Value("${custom.llm.model:}")
    private String customLlmModel;

    @Value("${custom.llm.api.key:}")
    private String customLlmApiKey;

    @Value("${custom.llm.context-window-tokens:0}")
    private int customLlmContextWindowTokens;

    @Value("${custom.llm.max-output-tokens:4096}")
    private int customLlmMaxOutputTokens = 4096;

    @Value("${custom.llm.structured-output-enabled:true}")
    private boolean customLlmStructuredOutputEnabled = true;

    public int getCustomLlmContextWindowTokens() { return customLlmContextWindowTokens; }
    public int getCustomLlmMaxOutputTokens() { return customLlmMaxOutputTokens; }
    public boolean isCustomLlmStructuredOutputEnabled() { return customLlmStructuredOutputEnabled; }

    /** Zero means unknown; this is operator/model configuration, never a tokenizer count. */
    public int getContextWindowTokens(ProviderId provider) {
        return LlmProvider.CUSTOM_OPENAI.id().equals(provider) ? getCustomLlmContextWindowTokens() : 0;
    }

    public int getMaxOutputTokens(ProviderId provider) {
        return LlmProvider.CUSTOM_OPENAI.id().equals(provider) ? getCustomLlmMaxOutputTokens() : 4096;
    }

    /** Public non-secret completion settings that affect the admitted model request. */
    public String completionConfigurationRevision(ProviderId provider) {
        if (!LlmProvider.CUSTOM_OPENAI.id().equals(provider)) return null;
        return "custom-completion-v1\0" + getCustomLlmContextWindowTokens()
                + "\0" + getCustomLlmMaxOutputTokens() + "\0" + isCustomLlmStructuredOutputEnabled()
                + (isCustomLlmStructuredOutputEnabled() ? "\0" + AssessmentCompletion.ROOT_SCHEMA + "\0" + AssessmentCompletion.CHILD_SCHEMA : "");
    }

    private final LocalEmbeddingService localEmbeddingService;
    private final ScenarioReplayProviders replays;
    private Map<ProviderId, LlmTransportExtension> externalProviders = Map.of();
    private Environment environment;
    private com.taxonomy.extension.api.plugin.ExtensionCatalog catalog;

    private ProviderRateQuotas providerQuotas = ProviderRateQuotas.NONE;

    /** The same startup port used by gateways supplies the public token contract only. */
    @Autowired(required = false)
    public void configureProviderQuotas(ProviderRateQuotas quotas) { providerQuotas = java.util.Objects.requireNonNull(quotas); }

    /** Local observation only; mutable remote model aliases cannot establish identical inference inputs. */
    public String verifiedInferenceIdentity(String provider) {
        if (isScenarioReplay(provider)) {
            return replays.find(new ProviderId(provider)).map(ScenarioReplayProviders.Replay::contentIdentity)
                    .filter(identity -> !identity.isBlank()).orElse(null);
        }
        if ("LOCAL_ONNX".equals(provider) && !isMockMode() && localEmbeddingService != null) {
            var artifact = localEmbeddingService.runtimeInformation().loadedArtifact();
            return artifact == null || artifact.inferenceIdentity() == null || artifact.inferenceIdentity().isBlank()
                    ? null : artifact.inferenceIdentity();
        }
        return null;
    }

    /** Null preserves every TPM-off identity byte; this never reserves quota or calls a transport. */
    public String tokenContractRevision(ProviderId provider) {
        if (provider.equals(LlmProvider.LOCAL_ONNX.id())) return null;
        var budget = providerQuotas.requiredBudget(provider);
        if (budget == null) return null;
        OpenAiResponsesTokenContract.requireContract(LlmProvider.builtin(provider).orElse(null),
                getOpenAiCompatibleUrl(provider), getOpenAiCompatibleModel(provider), budget);
        return OpenAiResponsesTokenContract.ADAPTER + "\0" + OpenAiResponsesTokenContract.MODEL
                + "\0input-text-v1\0truncation-disabled\0" + OpenAiResponsesTokenContract.COUNT_URL
                + "\0" + OpenAiResponsesTokenContract.GENERATION_URL + "\0" + budget.inputUpperBound()
                + "\0" + budget.maximumOutputTokens();
    }

    @Autowired
    void initializeExtensions(org.springframework.beans.factory.ObjectProvider<LlmTransportExtension> extensions,
                              Environment environment,
                              org.springframework.beans.factory.ObjectProvider<com.taxonomy.extension.api.plugin.ExtensionCatalog> catalogs) {
        var catalog = catalogs.getIfAvailable();
        this.catalog = catalog;
        if (catalog == null) {
            configureExtensions(extensions.orderedStream().filter(e -> !(e instanceof BuiltinLlmTransportExtension)).toList(), environment);
        } else {
            var leases = catalog.acquireAll(com.taxonomy.shared.extension.ExtensionKind.LLM_PROVIDER, LlmTransportExtension.class);
            try { configureExtensions(leases.stream().map(com.taxonomy.extension.api.plugin.ExtensionLease::extension)
                    .filter(e -> !(e instanceof BuiltinLlmTransportExtension)).toList(), environment); }
            finally { leases.forEach(com.taxonomy.extension.api.plugin.ExtensionLease::close); }
        }
    }

    void configureExtensions(List<LlmTransportExtension> extensions, Environment environment) {
        Map<ProviderId, LlmTransportExtension> validated = new LinkedHashMap<>();
        for (var extension : extensions) {
            ProviderId id = new ProviderId(extension.descriptor().providerId());
            if (LlmProvider.builtin(new ProviderId(id.value().replace('-', '_'))).isPresent()
                    || replays.owns(id)
                    || validated.putIfAbsent(id, extension) != null) {
                throw new IllegalStateException("Duplicate LLM provider ID: " + id);
            }
            if (extension.transport() == null
                    || !id.equals(new ProviderId(extension.transport().providerName()))) {
                throw new IllegalStateException("Provider transport identity mismatch: " + id);
            }
        }
        this.externalProviders = Map.copyOf(validated);
        this.environment = environment;
    }

    /** STARTUP-only transports have the lifetime of this application context. */
    List<LlmTransportExtension> externalTransports() { return List.copyOf(externalProviders.values()); }

    public ProviderId requireRegisteredProvider(String value) {
        ProviderId id = new ProviderId(value);
        if (replays.owns(id)) {
            if (replays.find(id).isEmpty())
                throw new IllegalArgumentException("No executable LLM provider registered: " + id);
            return id;
        }
        if (LlmProvider.builtin(id).isEmpty() && !externalProviders.containsKey(id)) {
            throw new IllegalArgumentException("No executable LLM provider registered: " + id);
        }
        return id;
    }

    public List<ProviderId> registeredProviderIds() {
        var ids = new java.util.TreeSet<ProviderId>(java.util.Comparator.comparing(ProviderId::value));
        for (LlmProvider builtin : LlmProvider.values()) ids.add(builtin.id());
        ids.addAll(externalProviders.keySet());
        return List.copyOf(ids);
    }

    private String externalSetting(ProviderId id, String setting, String fallback) {
        requireRegisteredProvider(id.value());
        return environment == null ? fallback : environment.getProperty(
                "taxonomy.llm.providers." + id.value().toLowerCase(Locale.ROOT) + "." + setting, fallback);
    }

    public String getApiKey(ProviderId id) {
        if (replays.owns(id)) return "";
        var builtin = LlmProvider.builtin(id);
        return builtin.isPresent() ? getApiKey(builtin.get()) : externalSetting(id, "api-key", "");
    }

    public boolean requiresApiKey(ProviderId id) {
        var builtin = LlmProvider.builtin(id);
        if (builtin.isPresent()) return builtin.get() != LlmProvider.CUSTOM_OPENAI
                && builtin.get() != LlmProvider.LOCAL_ONNX;
        requireRegisteredProvider(id.value());
        if (replays.owns(id)) return false;
        return externalProviders.get(id).descriptor().requiresApiKey();
    }

    public boolean hasConfiguredApiKey(ProviderId id) {
        return LlmProvider.builtin(id).map(this::hasConfiguredApiKey)
                .orElseGet(() -> hasText(getApiKey(id)));
    }

    public String getOpenAiCompatibleUrl(ProviderId id) {
        if (replays.owns(id)) return requireScenarioReplay(id).endpointIdentity();
        return LlmProvider.builtin(id).map(this::getOpenAiCompatibleUrl)
                .orElseGet(() -> externalSetting(id, "endpoint-identity", "plugin:" + id.value()));
    }

    public String getOpenAiCompatibleModel(ProviderId id) {
        if (replays.owns(id)) return requireScenarioReplay(id).model();
        return LlmProvider.builtin(id).map(this::getOpenAiCompatibleModel)
                .orElseGet(() -> externalSetting(id, "model", id.value()));
    }

    public boolean isProviderConfigured(ProviderId id) {
        var builtin = LlmProvider.builtin(id);
        if (builtin.isPresent()) return isProviderConfigured(builtin.get());
        if (replays.owns(id)) return replays.find(id).isPresent();
        var extension = externalProviders.get(id);
        return extension != null && (!extension.descriptor().requiresApiKey() || hasText(getApiKey(id)));
    }

    public String getProviderConfigurationError(ProviderId id) {
        var builtin = LlmProvider.builtin(id);
        if (builtin.isPresent()) return getProviderConfigurationError(builtin.get());
        if (replays.owns(id)) return replays.find(id).isPresent()
                ? null : "No executable LLM provider registered: " + id;
        if (!externalProviders.containsKey(id)) return "No executable LLM provider registered: " + id;
        return isProviderConfigured(id) ? null : "Provider credential is required for " + id;
    }

    public LlmProviderConfig(LocalEmbeddingService localEmbeddingService) {
        this(localEmbeddingService, ScenarioReplayProviders.NONE);
    }

    @Autowired
    public LlmProviderConfig(LocalEmbeddingService localEmbeddingService,
                             org.springframework.beans.factory.ObjectProvider<ScenarioReplayProviders> replays) {
        this(localEmbeddingService, replays.getIfAvailable(() -> ScenarioReplayProviders.NONE));
    }

    public LlmProviderConfig(LocalEmbeddingService localEmbeddingService, ScenarioReplayProviders replays) {
        this.replays = java.util.Objects.requireNonNull(replays, "replays");
        this.localEmbeddingService = localEmbeddingService;
    }

    /** Configured inference family; resolving a target never loads model weights. */
    public String getLocalModelId() {
        return localEmbeddingService.configuredModelId();
    }

    /** Structured, operator-facing validation result for {@code CUSTOM_OPENAI}. */
    public record CustomOpenAiConfigurationStatus(boolean valid, String code, String message) {
        static CustomOpenAiConfigurationStatus ready() {
            return new CustomOpenAiConfigurationStatus(true, "READY", "CUSTOM_OPENAI is configured.");
        }

        static CustomOpenAiConfigurationStatus invalid(String code, String message) {
            return new CustomOpenAiConfigurationStatus(false, code, message);
        }
    }

    public void setRequestProvider(LlmProvider provider) {
        setRequestProviderId(provider == null ? null : provider.id());
    }

    public void setRequestProviderId(ProviderId provider) {
        if (provider == null) requestProviderOverride.remove();
        else requestProviderOverride.set(requireRegisteredProvider(provider.value()));
    }

    public void clearRequestProvider() {
        requestProviderOverride.remove();
    }

    /** Bind the admitted provider identity, including MOCK, independently of this worker's defaults. */
    public RequestProviderScope withRequestProvider(String frozenProvider) {
        if (frozenProvider == null || frozenProvider.isBlank()) {
            throw new IllegalArgumentException("Frozen provider is required");
        }
        boolean mock = "MOCK".equalsIgnoreCase(frozenProvider.trim());
        ProviderId provider = mock ? null : requireRegisteredProvider(frozenProvider);
        com.taxonomy.extension.api.plugin.ExtensionLease<com.taxonomy.extension.api.llm.LlmProviderExtension> lease = null;
        // A scenario replay is classpath-owned; it has no plugin artifact to lease.
        if (catalog != null && !isScenarioReplay(provider)) {
            lease = catalog.acquire(new com.taxonomy.extension.api.plugin.ExtensionKey(
                    com.taxonomy.shared.extension.ExtensionKind.LLM_PROVIDER, mock ? "LOCAL_ONNX" : provider.value()),
                    com.taxonomy.extension.api.llm.LlmProviderExtension.class);
        }
        var scope = new RequestProviderScope(lease);
        if (provider == null) requestProviderOverride.remove(); else requestProviderOverride.set(provider);
        requestMockOverride.set(mock);
        providerScopes.set(scope);
        return scope;
    }

    /** Freeze the exact admitted artifact and public configuration before any quota reservation. */
    public com.taxonomy.extension.api.plugin.PluginInvocation captureProviderBinding(String provider) {
        boolean mock = "MOCK".equalsIgnoreCase(provider == null ? null : provider.trim());
        ProviderId id = mock ? new ProviderId("LOCAL_ONNX") : requireRegisteredProvider(provider);
        if (replays.owns(id)) return null;
        if (catalog == null) {
            if (mock || LlmProvider.builtin(id).isPresent()) return null; // isolated/legacy built-in integrations
            throw new ProviderPluginUnavailableException("PROVIDER_PLUGIN_UNAVAILABLE");
        }
        try (var lease = catalog.acquire(new com.taxonomy.extension.api.plugin.ExtensionKey(
                com.taxonomy.shared.extension.ExtensionKind.LLM_PROVIDER, id.value()),
                com.taxonomy.extension.api.llm.LlmProviderExtension.class)) {
            String revision = mock ? "mock-v1" : id.value().equals("LOCAL_ONNX")
                    ? "onnx:" + getLocalModelId() : publicConfiguration(id);
            var hash = java.security.MessageDigest.getInstance("SHA-256").digest(
                    ((mock ? "MOCK" : id.value()) + "\0" + revision).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return new com.taxonomy.extension.api.plugin.PluginInvocation(lease.plugin(), java.util.HexFormat.of().formatHex(hash));
        } catch (ProviderPluginUnavailableException unavailable) { throw unavailable; }
        catch (Exception unavailable) { throw new ProviderPluginUnavailableException("PROVIDER_PLUGIN_UNAVAILABLE"); }
    }

    private String publicConfiguration(ProviderId id) {
        String operatorRevision = "builtin-v1";
        if (LlmProvider.builtin(id).isEmpty()) {
            operatorRevision = externalSetting(id, "configuration-revision", "");
            if (!operatorRevision.matches("[A-Za-z0-9._-]{1,128}"))
                throw new ProviderPluginUnavailableException("PROVIDER_CONFIGURATION_REVISION_REQUIRED");
        }
        String endpoint = id.value().equals("GEMINI") ? GEMINI_URL : getOpenAiCompatibleUrl(id);
        try {
            URI uri = URI.create(endpoint == null ? "" : endpoint);
            // Credentials, query and fragment are never included, even if an old endpoint allowed them.
            endpoint = new URI(uri.getScheme(), null, uri.getHost(), uri.getPort(), uri.getPath(), null, null).toString();
        } catch (Exception invalid) { endpoint = "plugin:" + id.value(); }
        String model = id.value().equals("GEMINI") ? endpoint : getOpenAiCompatibleModel(id);
        String ordinary = operatorRevision + "\0" + endpoint + "\0" + model;
        String completionConfiguration = completionConfigurationRevision(id);
        if (completionConfiguration != null) ordinary += "\0" + completionConfiguration;
        String tokenContract = tokenContractRevision(id);
        return tokenContract == null ? ordinary : ordinary + "\0" + tokenContract;
    }

    public RequestProviderScope withRequestProvider(String provider,
            com.taxonomy.extension.api.plugin.PluginInvocation frozen) {
        if (frozen == null) {
            if (!"MOCK".equalsIgnoreCase(provider) && !isScenarioReplay(provider)
                    && LlmProvider.builtin(new ProviderId(provider)).isEmpty())
                throw new ProviderPluginUnavailableException("PROVIDER_BINDING_REQUIRED");
        } else {
            com.taxonomy.extension.api.plugin.PluginInvocation available;
            try { available = captureProviderBinding(provider); }
            catch (IllegalArgumentException unavailable) { throw new ProviderPluginUnavailableException("PROVIDER_PLUGIN_UNAVAILABLE"); }
            if (available == null || !frozen.plugin().equals(available.plugin()))
                throw new ProviderPluginUnavailableException("PROVIDER_PLUGIN_UNAVAILABLE");
            if (!frozen.configurationRevision().equals(available.configurationRevision()))
                throw new ProviderPluginUnavailableException("PROVIDER_CONFIGURATION_CHANGED");
        }
        try {
            var scope = withRequestProvider(provider);
            if (frozen != null && (scope.lease == null || !frozen.plugin().equals(scope.lease.plugin()))) {
                scope.close(); throw new ProviderPluginUnavailableException("PROVIDER_PLUGIN_UNAVAILABLE");
            }
            return scope;
        } catch (com.taxonomy.extension.api.plugin.ExtensionUnavailableException unavailable) {
            throw new ProviderPluginUnavailableException("PROVIDER_PLUGIN_UNAVAILABLE");
        }
    }

    public static final class RequestProviderScope implements AutoCloseable {
        private final Thread owner = Thread.currentThread();
        private final ProviderId previousProvider = requestProviderOverride.get();
        private final Boolean previousMock = requestMockOverride.get();
        private final RequestProviderScope previousScope = providerScopes.get();
        private boolean closed;

        private final com.taxonomy.extension.api.plugin.ExtensionLease<com.taxonomy.extension.api.llm.LlmProviderExtension> lease;
        private RequestProviderScope(com.taxonomy.extension.api.plugin.ExtensionLease<com.taxonomy.extension.api.llm.LlmProviderExtension> lease) {
            this.lease = lease;
        }

        @Override public void close() {
            if (closed) return;
            if (Thread.currentThread() != owner || providerScopes.get() != this) {
                throw new IllegalStateException("Provider scopes must close in order on their owning thread");
            }
            if (previousProvider == null) requestProviderOverride.remove(); else requestProviderOverride.set(previousProvider);
            if (previousMock == null) requestMockOverride.remove(); else requestMockOverride.set(previousMock);
            if (previousScope == null) providerScopes.remove(); else providerScopes.set(previousScope);
            closed = true;
            if (lease != null) lease.close();
        }
    }

    /** Compatibility accessor for built-in callers. New execution paths use the open ID. */
    public LlmProvider getActiveProvider() {
        return LlmProvider.builtin(getActiveProviderId()).orElseThrow(() ->
                new IllegalStateException("External provider requires the open provider-ID accessor"));
    }

    public ProviderId getActiveProviderId() {
        ProviderId override = requestProviderOverride.get();
        if (override != null) return requireRegisteredProvider(override.value());
        if (llmProviderConfig != null && !llmProviderConfig.isBlank()) {
            if (isScenarioReplay(llmProviderConfig))
                throw new IllegalArgumentException("A scenario replay can only be bound to a run, not configured globally");
            return requireRegisteredProvider(llmProviderConfig);
        }
        if (hasText(geminiApiKey)) return LlmProvider.GEMINI.id();
        if (hasText(openaiApiKey)) return LlmProvider.OPENAI.id();
        if (hasText(deepseekApiKey)) return LlmProvider.DEEPSEEK.id();
        if (hasText(qwenApiKey)) return LlmProvider.QWEN.id();
        if (hasText(llamaApiKey)) return LlmProvider.LLAMA.id();
        if (hasText(mistralApiKey)) return LlmProvider.MISTRAL.id();
        if (isCustomOpenAiConfigured()) return LlmProvider.CUSTOM_OPENAI.id();
        return LlmProvider.GEMINI.id();
    }

    public String getActiveProviderName() {
        if (isMockMode()) return "Mock";
        ProviderId id = getActiveProviderId();
        if (replays.owns(id)) return requireScenarioReplay(id).displayName();
        var builtin = LlmProvider.builtin(id);
        if (builtin.isEmpty()) return externalProviders.get(id).descriptor().providerName();
        return switch (builtin.get()) {
            case GEMINI -> "Gemini";
            case OPENAI -> "OpenAI";
            case DEEPSEEK -> "DeepSeek";
            case QWEN -> "Qwen";
            case LLAMA -> "Llama";
            case MISTRAL -> "Mistral";
            case CUSTOM_OPENAI -> "Custom OpenAI-compatible";
            case LOCAL_ONNX -> "Local (ONNX embeddings)";
        };
    }

    public List<String> getAvailableProviders() {
        List<String> providers = new ArrayList<>();
        providers.add("LOCAL_ONNX");
        if (hasText(geminiApiKey)) providers.add("GEMINI");
        if (hasText(openaiApiKey)) providers.add("OPENAI");
        if (hasText(deepseekApiKey)) providers.add("DEEPSEEK");
        if (hasText(qwenApiKey)) providers.add("QWEN");
        if (hasText(llamaApiKey)) providers.add("LLAMA");
        if (hasText(mistralApiKey)) providers.add("MISTRAL");
        if (isCustomOpenAiConfigured()) providers.add("CUSTOM_OPENAI");
        externalProviders.keySet().stream().filter(this::isProviderConfigured)
                .map(ProviderId::value).sorted().forEach(providers::add);
        return providers;
    }

    /**
     * Returns the transport credential. CUSTOM_OPENAI always returns either the real optional
     * bearer token or an internal no-auth marker, even when URL/model validation fails. This keeps
     * provider-agnostic callers from misdiagnosing an invalid endpoint as a missing API key.
     */
    public String getApiKey(LlmProvider provider) {
        return switch (provider) {
            case GEMINI -> geminiApiKey;
            case OPENAI -> openaiApiKey;
            case DEEPSEEK -> deepseekApiKey;
            case QWEN -> qwenApiKey;
            case LLAMA -> llamaApiKey;
            case MISTRAL -> mistralApiKey;
            case CUSTOM_OPENAI -> customOpenAiTransportApiKey();
            case LOCAL_ONNX -> null;
        };
    }

    public boolean hasConfiguredApiKey(LlmProvider provider) {
        return switch (provider) {
            case GEMINI -> hasText(geminiApiKey);
            case OPENAI -> hasText(openaiApiKey);
            case DEEPSEEK -> hasText(deepseekApiKey);
            case QWEN -> hasText(qwenApiKey);
            case LLAMA -> hasText(llamaApiKey);
            case MISTRAL -> hasText(mistralApiKey);
            case CUSTOM_OPENAI -> hasText(customLlmApiKey);
            case LOCAL_ONNX -> false;
        };
    }

    public String getOpenAiCompatibleUrl(LlmProvider provider) {
        return switch (provider) {
            case OPENAI -> OPENAI_URL;
            case DEEPSEEK -> DEEPSEEK_URL;
            case QWEN -> QWEN_URL;
            case LLAMA -> LLAMA_URL;
            case MISTRAL -> MISTRAL_URL;
            case CUSTOM_OPENAI -> trimToEmpty(customLlmUrl);
            default -> throw new IllegalArgumentException("Not an OpenAI-compatible provider: " + provider);
        };
    }

    public String getOpenAiCompatibleModel(LlmProvider provider) {
        return switch (provider) {
            case OPENAI -> OPENAI_MODEL;
            case DEEPSEEK -> DEEPSEEK_MODEL;
            case QWEN -> QWEN_MODEL;
            case LLAMA -> LLAMA_MODEL;
            case MISTRAL -> MISTRAL_MODEL;
            case CUSTOM_OPENAI -> trimToEmpty(customLlmModel);
            default -> throw new IllegalArgumentException("Unknown provider: " + provider);
        };
    }

    public String getGeminiUrl() {
        return GEMINI_URL;
    }

    public CustomOpenAiConfigurationStatus getCustomOpenAiConfigurationStatus() {
        var endpoint = validateCustomOpenAiConfiguration(customLlmUrl, customLlmModel);
        if (!endpoint.valid()) return endpoint;
        if (customLlmContextWindowTokens < 0 || customLlmContextWindowTokens > 1_000_000_000) {
            return CustomOpenAiConfigurationStatus.invalid("INVALID_CONTEXT_WINDOW",
                    "CUSTOM_LLM_CONTEXT_WINDOW_TOKENS must be 0 (unknown) or between 1 and 1000000000.");
        }
        if (customLlmMaxOutputTokens < 1 || customLlmMaxOutputTokens > 1_000_000) {
            return CustomOpenAiConfigurationStatus.invalid("INVALID_MAX_OUTPUT_TOKENS",
                    "CUSTOM_LLM_MAX_OUTPUT_TOKENS must be between 1 and 1000000.");
        }
        if (customLlmContextWindowTokens > 0 && customLlmMaxOutputTokens >= customLlmContextWindowTokens) {
            return CustomOpenAiConfigurationStatus.invalid("OUTPUT_RESERVATION_EXHAUSTS_CONTEXT",
                    "CUSTOM_LLM_MAX_OUTPUT_TOKENS must be smaller than CUSTOM_LLM_CONTEXT_WINDOW_TOKENS when the context window is known.");
        }
        return endpoint;
    }

    /** Shared validation used by readiness diagnostics and the HTTP gateway. */
    static CustomOpenAiConfigurationStatus validateCustomOpenAiConfiguration(
            String configuredUrl, String configuredModel) {
        if (!hasText(configuredUrl)) {
            return CustomOpenAiConfigurationStatus.invalid("MISSING_URL",
                    "CUSTOM_LLM_URL is required when LLM_PROVIDER=CUSTOM_OPENAI.");
        }
        if (!hasText(configuredModel)) {
            return CustomOpenAiConfigurationStatus.invalid("MISSING_MODEL",
                    "CUSTOM_LLM_MODEL is required when LLM_PROVIDER=CUSTOM_OPENAI.");
        }

        URI uri;
        try {
            uri = URI.create(configuredUrl.trim());
        } catch (IllegalArgumentException exception) {
            return CustomOpenAiConfigurationStatus.invalid("INVALID_URL",
                    "CUSTOM_LLM_URL is not a valid URI.");
        }

        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            return CustomOpenAiConfigurationStatus.invalid("UNSUPPORTED_SCHEME",
                    "CUSTOM_LLM_URL must use http or https.");
        }
        if (uri.getHost() == null) {
            return CustomOpenAiConfigurationStatus.invalid("MISSING_HOST",
                    "CUSTOM_LLM_URL must contain a host name.");
        }
        if (uri.getUserInfo() != null) {
            return CustomOpenAiConfigurationStatus.invalid("USER_INFO_NOT_ALLOWED",
                    "CUSTOM_LLM_URL must not contain credentials; use optional CUSTOM_LLM_API_KEY instead.");
        }
        String path = uri.getPath();
        if (path == null || !path.endsWith("/chat/completions")) {
            return CustomOpenAiConfigurationStatus.invalid("INVALID_PATH",
                    "CUSTOM_LLM_URL must end with /chat/completions.");
        }
        return CustomOpenAiConfigurationStatus.ready();
    }

    public boolean isCustomOpenAiConfigured() {
        return getCustomOpenAiConfigurationStatus().valid();
    }

    public boolean isProviderConfigured(LlmProvider provider) {
        return switch (provider) {
            case GEMINI -> hasText(geminiApiKey);
            case OPENAI -> hasText(openaiApiKey);
            case DEEPSEEK -> hasText(deepseekApiKey);
            case QWEN -> hasText(qwenApiKey);
            case LLAMA -> hasText(llamaApiKey);
            case MISTRAL -> hasText(mistralApiKey);
            case CUSTOM_OPENAI -> isCustomOpenAiConfigured();
            case LOCAL_ONNX -> localEmbeddingService.isAvailable();
        };
    }

    /** Returns a precise operator-facing reason when the selected provider is not ready. */
    public String getProviderConfigurationError(LlmProvider provider) {
        return switch (provider) {
            case GEMINI -> hasText(geminiApiKey) ? null : "GEMINI_API_KEY is required.";
            case OPENAI -> hasText(openaiApiKey) ? null : "OPENAI_API_KEY is required.";
            case DEEPSEEK -> hasText(deepseekApiKey) ? null : "DEEPSEEK_API_KEY is required.";
            case QWEN -> hasText(qwenApiKey) ? null : "DASHSCOPE_API_KEY is required.";
            case LLAMA -> hasText(llamaApiKey) ? null : "LLAMA_API_KEY is required.";
            case MISTRAL -> hasText(mistralApiKey) ? null : "MISTRAL_API_KEY is required.";
            case CUSTOM_OPENAI -> {
                CustomOpenAiConfigurationStatus status = getCustomOpenAiConfigurationStatus();
                yield status.valid() ? null : status.message();
            }
            case LOCAL_ONNX -> localEmbeddingService.isAvailable()
                    ? null
                    : "Local semantic embedding is disabled or unavailable. Set "
                    + "TAXONOMY_EMBEDDING_ENABLED=true and provide a local model or explicitly "
                    + "allow a runtime download.";
        };
    }

    public boolean hasAnyCloudApiKey() {
        return hasText(geminiApiKey)
                || hasText(openaiApiKey)
                || hasText(deepseekApiKey)
                || hasText(qwenApiKey)
                || hasText(llamaApiKey)
                || hasText(mistralApiKey)
                || hasText(customLlmApiKey);
    }

    public boolean hasAnyHttpProviderConfiguration() {
        return hasText(geminiApiKey)
                || hasText(openaiApiKey)
                || hasText(deepseekApiKey)
                || hasText(qwenApiKey)
                || hasText(llamaApiKey)
                || hasText(mistralApiKey)
                || isCustomOpenAiConfigured()
                || externalProviders.keySet().stream().anyMatch(this::isProviderConfigured);
    }

    public AiAvailabilityLevel getAvailabilityLevel() {
        if (isMockMode()) return AiAvailabilityLevel.FULL;
        ProviderId provider = getActiveProviderId();
        if (provider.equals(LlmProvider.LOCAL_ONNX.id())) {
            return localEmbeddingService.isAvailable()
                    ? AiAvailabilityLevel.LIMITED
                    : AiAvailabilityLevel.UNAVAILABLE;
        }
        if (isProviderConfigured(provider)) return AiAvailabilityLevel.FULL;
        return localEmbeddingService.isAvailable()
                ? AiAvailabilityLevel.LIMITED
                : AiAvailabilityLevel.UNAVAILABLE;
    }

    public boolean isAvailable() {
        return getAvailabilityLevel() != AiAvailabilityLevel.UNAVAILABLE;
    }

    public boolean isMockMode() {
        Boolean override = requestMockOverride.get();
        return override == null ? llmMock : override;
    }

    private String customOpenAiTransportApiKey() {
        return hasText(customLlmApiKey) ? customLlmApiKey : CUSTOM_NO_AUTH_API_KEY;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    /** True for provider ids in a scenario-replay namespace; such providers are only usable when bound to a run. */
    public boolean isScenarioReplay(ProviderId id) {
        return id != null && replays.owns(id);
    }

    public boolean isScenarioReplay(String provider) {
        if (provider == null || provider.isBlank() || "MOCK".equalsIgnoreCase(provider.strip())) return false;
        try {
            return isScenarioReplay(new ProviderId(provider.strip()));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /** Executable scenario replay for an owned provider id. */
    public ScenarioReplayProviders.Replay requireScenarioReplay(ProviderId id) {
        return replays.find(id).orElseThrow(() ->
                new IllegalArgumentException("No executable LLM provider registered: " + id));
    }
}
