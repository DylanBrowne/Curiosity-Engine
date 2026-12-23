package com.curiosityengine.pipeline.story;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class StoryTargetTest {

    @Test
    void sameInputGivesTheSameHash() {
        assertThat(target("Mill", "A mill", "One.", "Two.").inputSha256())
                .matches("[0-9a-f]{64}")
                .isEqualTo(target("Mill", "A mill", "One.", "Two.").inputSha256());
    }

    /** The place's revision and link are not shown to the picker, so they must not make it ask again. */
    @Test
    void onlyWhatThePickerSeesIsHashed() {
        StoryTarget other = new StoryTarget("Q2", "Mill", "A mill", 2, "https://example.org/other", List.of("One."));

        assertThat(other.inputSha256()).isEqualTo(target("Mill", "A mill", "One.").inputSha256());
    }

    @Test
    void differentInputsGiveDifferentHashes() {
        List<StoryTarget> targets = Arrays.asList(
                target("Old Mill", "A house", "One. Two."),
                target("Old", "Mill A house", "One. Two."),
                target("Old MillA house", null, "One. Two."),
                target("Old Mill", "A house", "One.", "Two."),
                target("Old Mill", "A houseOne. Two."),
                target("Old Mill", null, "One. Two."),
                target("Old Mill", "", "One. Two."),
                target("Old Mill", "null", "One. Two."),
                target("Old Mill", "A house", "Two.", "One."));

        assertThat(targets).extracting(StoryTarget::inputSha256).doesNotHaveDuplicates();
    }

    private static StoryTarget target(String label, String description, String... sentences) {
        return new StoryTarget("Q1", label, description, 1, "https://example.org", List.of(sentences));
    }
}
