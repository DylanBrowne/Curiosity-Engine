package com.curiosityengine.pipeline.story;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class StoryPropertiesTest {

    @Test
    void everyTypeOnTheListMustBeAWikidataId() {
        for (String type : Arrays.asList("radio station", "q14350", "Q0", "Q14350 ", "P31", "", null)) {
            assertThatThrownBy(() -> new StoryProperties(Arrays.asList("Q1", type), 2, 0, ""))
                    .as(String.valueOf(type))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("curiosity.stories.not-a-destination");
        }
    }

    @Test
    void listAndAttemptsMustBeUsable() {
        assertThatThrownBy(() -> new StoryProperties(null, 2, 0, ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StoryProperties(List.of(), 2, 0, ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StoryProperties(List.of("Q1"), 0, 0, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("curiosity.stories.max-attempts");
        assertThatThrownBy(() -> new StoryProperties(List.of("Q1"), 2, -1, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("curiosity.stories.retry-delay-ms");
        assertThat(new StoryProperties(List.of("Q1"), 1, 0, null).approvedPicker()).isEmpty();
    }
}
