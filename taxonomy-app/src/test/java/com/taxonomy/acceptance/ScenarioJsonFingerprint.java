package com.taxonomy.acceptance;

import com.taxonomy.identity.StableIdentityHash;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Objects;

/** The existing compact-JSON/UTF-8 fingerprint, without materializing a full JSON String and byte[]. */
public final class ScenarioJsonFingerprint {
    private static final ObjectMapper JSON = new ObjectMapper();
    private ScenarioJsonFingerprint() { }

    public static String sha256(JsonNode value) {
        Objects.requireNonNull(value);
        return StableIdentityHash.sha256Utf8(writer -> JSON.writeValue(writer, value));
    }
}
