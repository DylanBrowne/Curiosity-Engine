package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class EnrichPropertiesTest {

    @Test
    void defaultsBindAsFourIntactRegexes() {
        // The regexes contain commas ({2,}); they must not be split into extra list elements.
        EnrichProperties properties = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("curiosity.enrich", EnrichProperties.class);

        assertThat(properties.thumbWidth()).isEqualTo(800);
        assertThat(properties.allowedImageLicenses()).containsExactly(
                "^pd$",
                "^cc0$",
                "^cc-by-\\d+(\\.\\d+)?(-[a-z]{2,})?$",
                "^cc-by-sa-\\d+(\\.\\d+)?(-[a-z]{2,})?$");
    }

    @Test
    void rejectsNonPositiveThumbWidthAndEmptyAllowList() {
        assertThatThrownBy(() -> new EnrichProperties(0, List.of("^pd$")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new EnrichProperties(800, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new EnrichProperties(800, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
