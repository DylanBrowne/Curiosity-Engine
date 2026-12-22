package com.curiosityengine.pipeline.enrich;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for the {@code enrich} job ({@code curiosity.enrich.*}).
 *
 * @param thumbWidth           width in pixels of the Commons thumbnail URL we request
 * @param allowedImageLicenses regexes matched against the lower-cased Commons {@code License} code;
 *                             an image is accepted only if one matches. The defaults admit public
 *                             domain, CC0, CC BY and CC BY-SA, including ported versions such as
 *                             {@code cc-by-sa-3.0-de}, plus the Free Art License ({@code fal}) and
 *                             Commons' {@code {{Attribution}}} license ({@code attribution}).
 * @param licenseCodesByShortName {@code Name=code} pairs used only when Commons gives no {@code License}
 *                             code: a file whose {@code LicenseShortName} equals {@code Name} (case
 *                             ignored) gets {@code code}, which must then pass the allow-list. Such
 *                             files always require attribution. A name missing here (for example GFDL)
 *                             stays without a code and is rejected. An explicit list, not a rule that
 *                             derives codes from names, so nothing is admitted that was not chosen.
 */
@ConfigurationProperties("curiosity.enrich")
public record EnrichProperties(
        @DefaultValue("800") int thumbWidth,
        @DefaultValue({
            "^pd$",
            "^cc0$",
            "^cc-by-\\d+(\\.\\d+)?(-[a-z]{2,})?$",
            "^cc-by-sa-\\d+(\\.\\d+)?(-[a-z]{2,})?$",
            "^fal$",
            "^attribution$"
        }) List<String> allowedImageLicenses,
        @DefaultValue({"FAL=fal", "Attribution=attribution"}) List<String> licenseCodesByShortName) {

    public EnrichProperties {
        if (thumbWidth <= 0) {
            throw new IllegalArgumentException("curiosity.enrich.thumb-width must be > 0");
        }
        if (allowedImageLicenses == null || allowedImageLicenses.isEmpty()) {
            throw new IllegalArgumentException("curiosity.enrich.allowed-image-licenses must not be empty");
        }
        allowedImageLicenses = List.copyOf(allowedImageLicenses);
        licenseCodesByShortName = licenseCodesByShortName == null ? List.of() : List.copyOf(licenseCodesByShortName);
        for (String pair : licenseCodesByShortName) {
            int eq = pair.indexOf('=');
            if (eq <= 0 || pair.substring(0, eq).isBlank() || pair.substring(eq + 1).isBlank()) {
                throw new IllegalArgumentException(
                        "curiosity.enrich.license-codes-by-short-name entries must be Name=code: " + pair);
            }
        }
    }
}
