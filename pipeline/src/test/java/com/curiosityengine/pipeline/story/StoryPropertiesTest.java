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
            assertThatThrownBy(() -> new StoryProperties(Arrays.asList("Q1", type), 2, ""))
                    .as(String.valueOf(type))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("curiosity.stories.not-a-destination");
        }
    }

    @Test
    void listAndAttemptsMustBeUsable() {
        assertThatThrownBy(() -> new StoryProperties(null, 2, ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StoryProperties(List.of(), 2, ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StoryProperties(List.of("Q1"), 0, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("curiosity.stories.max-attempts");
        assertThat(new StoryProperties(List.of("Q1"), 1, null).approvedPicker()).isEmpty();
    }
}
