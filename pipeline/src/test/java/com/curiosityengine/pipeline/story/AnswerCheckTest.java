package com.curiosityengine.pipeline.story;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.story.StoryAnswer.Hook;
import com.curiosityengine.pipeline.story.StoryAnswer.None;
import com.curiosityengine.pipeline.story.StoryAnswer.Rejected;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AnswerCheckTest {

    private static final int SENTENCES = 3;

    @ParameterizedTest
    @ValueSource(ints = {1, 3})
    void valid(int sentenceNo) {
        assertThat(check("{\"destination\": true, \"sentence\": " + sentenceNo + "}"))
                .isEqualTo(new Hook(sentenceNo));
    }

    @Test
    void extraFieldsAreIgnored() {
        assertThat(check("{\"why\": \"a fire\", \"destination\": true, \"sentence\": 2}")).isEqualTo(new Hook(2));
    }

    @Test
    void nullSentenceIsNone() {
        assertThat(check("{\"destination\": true, \"sentence\": null}")).isEqualTo(new None());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"destination\": false, \"sentence\": 2}",
            "{\"destination\": false, \"sentence\": 99}",
            "{\"destination\": false}"})
    void notADestinationIsNoneWhateverTheSentenceSays(String reply) {
        assertThat(check(reply)).isEqualTo(new None());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "4"})
    void sentenceOutOfRange(String sentenceNo) {
        assertThat(check("{\"destination\": true, \"sentence\": " + sentenceNo + "}"))
                .isEqualTo(new Rejected("story: sentence number out of range"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2.5", "2.0", "\"2\"", "true", "[2]", "3000000000", "4294967297"})
    void sentenceThatIsNotAWholeNumber(String sentenceNo) {
        assertThat(check("{\"destination\": true, \"sentence\": " + sentenceNo + "}"))
                .isEqualTo(new Rejected("story: sentence is not a whole number"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "I cannot help with that.", "\"a string\"", "[1]", "2", "null",
            "{\"destination\": true, \"sentence\": 1", "{\"destination\": true, \"sentence\": 1} Done.",
            "```json\n{\"destination\": true, \"sentence\": 1}\n```"})
    void notAJsonObject(String reply) {
        assertThat(check(reply)).isEqualTo(new Rejected("story: not a JSON object"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"sentence\": 1}",
            "{\"destination\": null, \"sentence\": 1}",
            "{\"destination\": \"true\", \"sentence\": 1}",
            "{\"destination\": 0, \"sentence\": 1}"})
    void destinationMissingOrNotABoolean(String reply) {
        assertThat(check(reply)).isEqualTo(new Rejected("story: destination is not true or false"));
    }

    @Test
    void missingSentence() {
        assertThat(check("{\"destination\": true}")).isEqualTo(new Rejected("story: no sentence field"));
    }

    private static StoryAnswer check(String reply) {
        return AnswerCheck.check(reply, SENTENCES);
    }
}
