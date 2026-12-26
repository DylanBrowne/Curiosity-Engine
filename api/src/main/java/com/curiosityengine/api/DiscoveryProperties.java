package com.curiosityengine.api;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * What the API leads to (ADR 0012).
 *
 * @param littleKnownShare how many of the places it picks have no hook, from 0 to 1. They are the lesser-known ones, whose
 *                         text says too little for a reason to go.
 */
@ConfigurationProperties("curiosity.api")
public record DiscoveryProperties(@DefaultValue("0.25") double littleKnownShare) {

    /** Stops the start if the share is none. Written this way around, it also refuses NaN. */
    public DiscoveryProperties {
        if (!(littleKnownShare >= 0 && littleKnownShare <= 1)) {
            throw new IllegalArgumentException("curiosity.api.little-known-share must be from 0 to 1");
        }
    }
}
