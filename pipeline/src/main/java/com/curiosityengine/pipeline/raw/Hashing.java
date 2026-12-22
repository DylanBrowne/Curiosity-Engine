package com.curiosityengine.pipeline.raw;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Content hashing shared by the raw stores. */
final class Hashing {

    private Hashing() {}

    /**
     * Hash of the payload JSON as serialised by the client (not the stored jsonb, which reorders keys).
     * The payload includes {@code lastrevid}, so every new upstream revision, including a revert to
     * old content, hashes differently and gets its own row.
     */
    static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }
}
