package com.curiosityengine.pipeline.story;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;

class StoryPropertiesTest {

    /**
     * A run of pick-stories costs money, so application.yml must not turn the picker on. The file is read without a
     * Spring context, because the tests' base class blanks the model.
     */
    @Test
    void applicationYmlSetsNoModel() throws IOException {
        assertThat(new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml")))
                .isNotEmpty().noneMatch(source -> source.containsProperty("curiosity.stories.model"));
    }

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
    void approvedPickerNamesAModelAndAPromptVersion() {
        for (String picker : List.of("test-model/1", "qwen3:14b/2", "hf.co/org/model:q4/12")) {
            assertThat(new StoryProperties(List.of("Q1"), 1, 0, picker).approvedPicker()).isEqualTo(picker);
        }
    }

    @Test
    void approvedPickerThatIsBadlyWrittenIsRefused() {
        for (String picker : List.of("test-model", "test-model/", "/1", "test-model/0", "test-model/01",
                "test-model/1.5", "test-model/v1", "test-model:1", "hf.co/org/model", " test-model/1",
                "test-model /1", "test-model/1 ", " ")) {
            assertThatThrownBy(() -> new StoryProperties(List.of("Q1"), 1, 0, picker))
                    .as("'%s'", picker)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("curiosity.stories.approved-picker")
                    .hasMessageContaining(picker);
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
