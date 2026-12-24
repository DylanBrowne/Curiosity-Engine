package com.curiosityengine.pipeline.raw;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Content hashing shared by the raw stores and by what is derived from them. */
public final class Hashing {

    private Hashing() {}

    /**
     * The SHA-256 of the text's UTF-8 bytes, in hex. The raw stores hash the payload JSON as serialised by the client
     * (not the stored jsonb, which reorders keys). That payload includes {@code lastrevid}, so every new upstream
     * revision, including a revert to old content, hashes differently and gets its own row.
     */
    public static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }
}
