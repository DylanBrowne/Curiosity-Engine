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
 *                             {@code cc-by-sa-3.0-de}.
 */
@ConfigurationProperties("curiosity.enrich")
public record EnrichProperties(
        @DefaultValue("800") int thumbWidth,
        @DefaultValue({
            "^pd$",
            "^cc0$",
            "^cc-by-\\d+(\\.\\d+)?(-[a-z]{2,})?$",
            "^cc-by-sa-\\d+(\\.\\d+)?(-[a-z]{2,})?$"
        }) List<String> allowedImageLicenses) {

    public EnrichProperties {
        if (thumbWidth <= 0) {
            throw new IllegalArgumentException("curiosity.enrich.thumb-width must be > 0");
        }
        if (allowedImageLicenses == null || allowedImageLicenses.isEmpty()) {
            throw new IllegalArgumentException("curiosity.enrich.allowed-image-licenses must not be empty");
        }
        allowedImageLicenses = List.copyOf(allowedImageLicenses);
    }
}
