package com.curiosityengine.pipeline.enrich;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Decides whether a Commons {@code License} code is on the configured allow-list, and supplies a code
 * for the few licenses Commons names without one ({@link EnrichProperties#licenseCodesByShortName()}).
 */
@Component
public class LicensePolicy {

    private final List<Pattern> allowed;
    private final Map<String, String> codesByShortName = new HashMap<>();

    public LicensePolicy(EnrichProperties properties) {
        this.allowed = properties.allowedImageLicenses().stream().map(Pattern::compile).toList();
        for (String pair : properties.licenseCodesByShortName()) {
            int eq = pair.indexOf('=');
            codesByShortName.put(normalize(pair.substring(0, eq)), normalize(pair.substring(eq + 1)));
        }
    }

    /** The configured code for a license short name (case and surrounding space ignored), or null. */
    public String codeForShortName(String shortName) {
        return shortName == null ? null : codesByShortName.get(normalize(shortName));
    }

    private static String normalize(String s) {
        return s.strip().toLowerCase(Locale.ROOT);
    }

    /** Lower-cases the code, then requires a full match of any allow-list regex. Null or blank: false. */
    public boolean allows(String licenseCode) {
        if (licenseCode == null || licenseCode.isBlank()) {
            return false;
        }
        String code = licenseCode.strip().toLowerCase(Locale.ROOT);
        return allowed.stream().anyMatch(p -> p.matcher(code).matches());
    }
}
