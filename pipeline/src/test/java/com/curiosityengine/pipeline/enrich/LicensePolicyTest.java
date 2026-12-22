package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class LicensePolicyTest {

    private final LicensePolicy policy = new LicensePolicy(new EnrichProperties(
            800,
            List.of(
                    "^pd$",
                    "^cc0$",
                    "^cc-by-\\d+(\\.\\d+)?(-[a-z]{2,})?$",
                    "^cc-by-sa-\\d+(\\.\\d+)?(-[a-z]{2,})?$"), List.of()));

    @Test
    void licensePolicyTable() {
        for (String ok : List.of("pd", "cc0", "cc-by-2.0", "cc-by-sa-4.0", "CC-BY-SA-3.0", "cc-by-sa-3.0-de")) {
            assertThat(policy.allows(ok)).as(ok).isTrue();
        }
        for (String no : new String[] {"cc-by-nc-2.0", "cc-by-nd-4.0", "gfdl", "", "  ", null}) {
            assertThat(policy.allows(no)).as(String.valueOf(no)).isFalse();
        }
    }

    @Test
    void requiresFullMatchNotSubstring() {
        assertThat(policy.allows("pd-old")).isFalse();
        assertThat(policy.allows("xcc0")).isFalse();
    }
}
