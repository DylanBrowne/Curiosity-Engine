package com.curiosityengine.pipeline.enrich;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Decides whether a Commons {@code License} code is on the configured allow-list. */
@Component
public class LicensePolicy {

    private final List<Pattern> allowed;

    public LicensePolicy(EnrichProperties properties) {
        this.allowed = properties.allowedImageLicenses().stream().map(Pattern::compile).toList();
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
