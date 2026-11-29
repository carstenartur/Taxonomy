package com.taxonomy.analysis.dto;

import java.util.List;
import java.util.regex.Pattern;

/** Public, credential-free descriptions of AI targets that Taxonomy can address. */
public final class AiTargetDtos {

    private AiTargetDtos() {
    }

    public enum AiTargetMode {
        REMOTE,
        LOCAL,
        MOCK,
        REPLAY
    }

    public enum AiTargetHealth {
        READY,
        UNAVAILABLE
    }

    /** Conservative input limits applied before provider dispatch. */
    public record PromptBudget(
            int maxInputCharacters,
            int maxInputBytes,
            int estimatedMaxInputTokens) {
    }

    /**
     * Stable, non-secret identity of one configured model endpoint.
     *
     * <p>The configuration fingerprint identifies endpoint/model/budget changes
     * without exposing credentials or the custom endpoint URL.</p>
     */
    public record AiTargetDescriptor(
            String targetId,
            String displayName,
            String provider,
            String model,
            AiTargetMode mode,
            AiTargetHealth health,
            boolean available,
            boolean providerStreamingSupported,
            boolean providerCancellationSupported,
            PromptBudget promptBudget,
            String configurationFingerprint,
            String unavailableReason) {
        // Public model identifiers can contain an owner namespace and a tag.
        // Require ordinary name segments so URLs, absolute paths and traversal are omitted.
        private static final String MODEL_SEGMENT = "[A-Za-z0-9][A-Za-z0-9._-]*";
        private static final Pattern MODEL_ID = Pattern.compile(
                "(?:" + MODEL_SEGMENT + "/)?" + MODEL_SEGMENT + "(?::" + MODEL_SEGMENT + ")?");

        /** Public alias suitable for display and immutable handoff records. */
        public String publicModelId() {
            return model != null && model.length() <= 128 && !"unspecified".equals(model)
                    && MODEL_ID.matcher(model).matches() ? model : null;
        }
    }

    public record AiTargetCatalogView(
            AiTargetDescriptor activeTarget,
            List<AiTargetDescriptor> targets) {
    }
}
