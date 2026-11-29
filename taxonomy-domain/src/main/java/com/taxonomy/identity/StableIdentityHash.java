package com.taxonomy.identity;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Consumer;

/**
 * Stable SHA-256 representation for compatibility-sensitive persisted identifiers.
 *
 * <p>The UTF-8 encoding and lowercase hexadecimal representation are part of the
 * persistence contract. Callers own the input framing; this type owns only the
 * byte-for-byte digest representation.</p>
 */
public final class StableIdentityHash {

    private StableIdentityHash() {
    }

    public static String sha256(String value) {
        return HexFormat.of().formatHex(newDigest().digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    /** Digest the same UTF-8 text incrementally, including the String encoder's handling of unmatched surrogates. */
    public static String sha256Utf8(Consumer<Writer> writeText) {
        var digest = newDigest();
        try (var output = new DigestOutputStream(OutputStream.nullOutputStream(), digest);
             var writer = new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8))) {
            writeText.accept(writer);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
