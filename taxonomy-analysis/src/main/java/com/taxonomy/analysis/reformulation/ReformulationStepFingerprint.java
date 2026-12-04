package com.taxonomy.analysis.reformulation;

import com.taxonomy.extension.api.plugin.PluginInvocation;
import com.taxonomy.identity.StableIdentityHash;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

/** Frozen execution contract shared by recovery lookup and deterministic recorded-input replay. */
public record ReformulationStepFingerprint(String provider, String model, String endpointHash, String prompt,
        String promptVersion, String schemaVersion, Map<String,String> reconciliation, PluginInvocation providerBinding) {
    /** Use the checkpoint mapper configured with ordered map keys, just as for stored checkpoint values. */
    public String forInput(ObjectMapper checkpointJson, Object input, Class<?> resultType) {
        String fingerprint = StableIdentityHash.sha256Utf8(writer -> checkpointJson.writeValue(writer, Map.ofEntries(
                Map.entry("format", "reformulation-step-v1"),
                Map.entry("inputEncoding", ReformulationPromptBuilder.INPUT_ENCODING_VERSION),
                Map.entry("provider", provider), Map.entry("model", model), Map.entry("endpointHash", endpointHash),
                Map.entry("prompt", prompt), Map.entry("promptVersion", promptVersion), Map.entry("schemaVersion", schemaVersion),
                Map.entry("reconciliation", reconciliation), Map.entry("resultType", resultType.getName()), Map.entry("input", input))));
        return providerBinding == null ? fingerprint
                : StableIdentityHash.sha256(fingerprint + "\n" + checkpointJson.writeValueAsString(providerBinding));
    }
}
